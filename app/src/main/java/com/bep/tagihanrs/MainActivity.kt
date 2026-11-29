package com.bep.tagihanrs

import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.text.Editable
import android.text.Html
import android.text.TextWatcher
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.bep.tagihanrs.databinding.ActivityMainBinding
import com.bep.tagihanrs.model.ParsedReport
import com.bep.tagihanrs.model.SheetInfo
import com.bep.tagihanrs.model.TagihanItem
import com.bep.tagihanrs.ui.TagihanAdapter
import com.bep.tagihanrs.util.OneDriveHelper
import com.bep.tagihanrs.util.XlsxParser
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val adapter = TagihanAdapter()
    private val numberFormat = NumberFormat.getNumberInstance(Locale("in", "ID"))

    private var availableSheets: List<SheetInfo> = emptyList()
    private var penjabOptions: List<String> = listOf("Semua Sales")
    private var currentReport: ParsedReport? = null
    private var activeTabIndex: Int = 0

    private var allItems: List<TagihanItem> = emptyList()
    private var rawTotalTagihan: Long = 0L

    private var ignoreSheetSelection = false
    private var ignorePenjabSelection = false

    private val prefs by lazy { getSharedPreferences("cek_jadwal_tagihan_prefs", Context.MODE_PRIVATE) }
    private val cachedExcelFile by lazy { File(filesDir, "cached_tagihan.xlsx") }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupRecyclerView()
        setupListeners()
        updatePenjabSpinner(emptyList())
        loadInitialData()
    }

    private fun setupRecyclerView() {
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter
    }

    private fun setupListeners() {
        binding.btnPaste.setOnClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val text = clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
            if (text.isNotBlank()) {
                binding.etUrlOneDrive.setText(text.trim())
            } else {
                Toast.makeText(this, "Clipboard kosong", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnFetch.setOnClickListener {
            val url = binding.etUrlOneDrive.text.toString().trim()
            if (url.isBlank()) {
                Toast.makeText(this, "Masukkan URL OneDrive terlebih dahulu", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            fetchFromOneDrive(url)
        }

        binding.swipeRefresh.setOnRefreshListener {
            val url = binding.etUrlOneDrive.text.toString().trim()
            if (url.isNotBlank()) {
                fetchFromOneDrive(url)
            } else {
                binding.swipeRefresh.isRefreshing = false
            }
        }

        binding.btnHistory.setOnClickListener {
            showHistoryDialog()
        }

        binding.btnAbout.setOnClickListener {
            showAboutAndChangelogDialog()
        }

        binding.tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) {
                activeTabIndex = tab?.position ?: 0
                refreshActiveTabDisplay()
            }

            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {}
        })

        binding.spinnerSheet.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (ignoreSheetSelection) {
                    ignoreSheetSelection = false
                    return
                }
                val selectedSheet = availableSheets.getOrNull(position) ?: return
                prefs.edit().putString("last_sheet_name", selectedSheet.name).apply()
                loadSheetFromCache(selectedSheet)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        binding.spinnerPenjab.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (ignorePenjabSelection) {
                    ignorePenjabSelection = false
                    return
                }
                applyFilter()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                applyFilter()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        binding.chipGroupFilter.setOnCheckedStateChangeListener { _, _ ->
            applyFilter()
        }
    }

    private fun loadInitialData() {
        val lastUrl = prefs.getString("last_url", "").orEmpty()
        binding.etUrlOneDrive.setText(lastUrl)

        if (cachedExcelFile.exists()) {
            val lastSync = prefs.getString("last_sync_time", "-").orEmpty()
            binding.tvLastSync.text = "Mode Offline Cache • Terakhir update: $lastSync"
            parseAvailableSheets(selectLastSheet = false)
        }
    }

    private fun fetchFromOneDrive(url: String) {
        binding.swipeRefresh.isRefreshing = true
        binding.btnFetch.isEnabled = false

        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    OneDriveHelper.downloadXlsxFile(url, cachedExcelFile)
                }

                val nowStr = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())
                prefs.edit()
                    .putString("last_url", url)
                    .putString("last_sync_time", nowStr)
                    .apply()

                saveUrlToHistory(url)
                binding.tvLastSync.text = "Tersinkronisasi • $nowStr"
                parseAvailableSheets(selectLastSheet = true)
                Toast.makeText(this@MainActivity, "Data jadwal berhasil diperbarui", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(
                    this@MainActivity,
                    "Gagal mengambil data: ${e.message}",
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                binding.swipeRefresh.isRefreshing = false
                binding.btnFetch.isEnabled = true
            }
        }
    }

    private fun parseAvailableSheets(selectLastSheet: Boolean) {
        lifecycleScope.launch {
            try {
                val sheets = withContext(Dispatchers.IO) {
                    XlsxParser.getSheets(cachedExcelFile)
                }
                availableSheets = sheets

                val spinnerAdapter = ArrayAdapter(
                    this@MainActivity,
                    android.R.layout.simple_spinner_item,
                    sheets.map { it.name }
                ).apply {
                    setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                }

                ignoreSheetSelection = true
                binding.spinnerSheet.adapter = spinnerAdapter

                if (sheets.isNotEmpty()) {
                    val targetIndex = if (selectLastSheet) {
                        sheets.lastIndex
                    } else {
                        val savedSheet = prefs.getString("last_sheet_name", null)
                        sheets.indexOfFirst { it.name == savedSheet }
                            .let { if (it >= 0) it else sheets.lastIndex }
                    }

                    val targetSheet = sheets[targetIndex]
                    prefs.edit().putString("last_sheet_name", targetSheet.name).apply()
                    binding.spinnerSheet.setSelection(targetIndex, false)
                    loadSheetFromCache(targetSheet)
                }
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Error membaca sheet: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun loadSheetFromCache(sheet: SheetInfo) {
        lifecycleScope.launch {
            try {
                val report = withContext(Dispatchers.IO) {
                    XlsxParser.parseSheet(cachedExcelFile, sheet)
                }
                currentReport = report
                binding.tabLayout.getTabAt(0)?.text = "Jadwal (${report.jadwalItems.size})"
                binding.tabLayout.getTabAt(1)?.text = "Belum Tuntas (${report.belumTuntasItems.size})"
                refreshActiveTabDisplay()
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Gagal memproses sheet: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun refreshActiveTabDisplay() {
        val report = currentReport ?: return
        if (activeTabIndex == 0) {
            binding.tvReportTitle.text = report.jadwalTitle
            allItems = report.jadwalItems
            rawTotalTagihan = report.jadwalTotal
            binding.chipSus.visibility = View.VISIBLE
        } else {
            binding.tvReportTitle.text = report.belumTuntasTitle
            allItems = report.belumTuntasItems
            rawTotalTagihan = report.belumTuntasTotal
            if (binding.chipGroupFilter.checkedChipId == R.id.chipSus) {
                binding.chipAll.isChecked = true
            }
            binding.chipSus.visibility = View.GONE
        }

        updatePenjabSpinner(allItems)
        applyFilter()
    }

    private fun updatePenjabSpinner(items: List<TagihanItem>) {
        val previousSelected = penjabOptions.getOrNull(binding.spinnerPenjab.selectedItemPosition)
        val distinctSales = items
            .map { it.penjab.trim() }
            .filter { name ->
                name.isNotBlank() && name.any { it.isLetter() }
            }
            .distinct()
            .sorted()

        penjabOptions = listOf("Semua Sales") + distinctSales

        val penjabAdapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            penjabOptions
        ).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }

        ignorePenjabSelection = true
        binding.spinnerPenjab.adapter = penjabAdapter

        val restoredIndex = previousSelected?.let { penjabOptions.indexOf(it) } ?: 0
        binding.spinnerPenjab.setSelection(if (restoredIndex >= 0) restoredIndex else 0, false)
    }

    private fun applyFilter() {
        val query = binding.etSearch.text.toString().trim().lowercase()
        val checkedChipId = binding.chipGroupFilter.checkedChipId
        val selectedPenjabPos = binding.spinnerPenjab.selectedItemPosition
        val selectedPenjab = if (selectedPenjabPos > 0) penjabOptions.getOrNull(selectedPenjabPos) else null

        val filtered = allItems.filter { item ->
            val matchPenjab = selectedPenjab == null ||
                item.penjab.trim().equals(selectedPenjab, ignoreCase = true)

            val matchQuery = query.isEmpty() ||
                item.namaToko.lowercase().contains(query) ||
                item.id.lowercase().contains(query) ||
                item.upline.lowercase().contains(query) ||
                item.penjab.lowercase().contains(query)

            val matchChip = when (checkedChipId) {
                R.id.chipSus -> item.isSuspended
                R.id.chipNote -> item.jadwalCatatan.isNotBlank()
                R.id.chipLimitZero -> item.limit == 0L
                else -> true
            }

            matchPenjab && matchQuery && matchChip
        }

        adapter.submitList(filtered)

        val displayTotal = if (filtered.size == allItems.size) {
            rawTotalTagihan
        } else {
            filtered.sumOf { it.saldo }
        }

        binding.tvTotalTagihan.text = "Rp ${numberFormat.format(displayTotal)}"
        binding.tvTotalToko.text = "${filtered.size} Toko"
        binding.tvEmptyState.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun showAboutAndChangelogDialog() {
        val htmlContent = """
            <b>Cek Jadwal Tagihan</b><br/>
            Versi: <b>v${BuildConfig.VERSION_NAME}</b> (Build #${BuildConfig.VERSION_CODE})<br/><br/>
            <b>Tentang Aplikasi:</b><br/>
            Aplikasi pemantau jadwal penagihan dan tagihan belum tuntas reseller langsung dari tautan publik Excel OneDrive tanpa perlu login akun Microsoft.<br/><br/>
            <b>Riwayat Versi (Changelog):</b><br/><br/>
            <b>• v1.3.x (Terbaru)</b><br/>
            - Menambahkan tab menu <b>Belum Tuntas</b> untuk memantau daftar <i>BELUM TUNTAS &amp; RS SUSPEND/ZERO</i> yang berada di bawah tabel jadwal pada sheet yang sama.<br/>
            - Pemetaan otomatis susunan kolom tabel Belum Tuntas (<code>ID</code>, <code>UPLINE</code>, <code>NAMA TOKO</code>, <code>LIMIT</code>, <code>SALDO</code>, <code>PENJAB</code>, <code>JADWAL</code>, <code>AKTIVITAS TERAKHIR</code>).<br/>
            - Filter pencarian, pilihan Sales/Penjab, serta ringkasan total nominal menyesuaikan tab yang sedang dibuka.<br/><br/>
            <b>• v1.2.x</b><br/>
            - Membaca seluruh blok tabel sales dalam satu sheet secara utuh.<br/>
            - Menambahkan kotak dropdown filter <b>Sales / Penjab</b> dan otomatis memilih sheet terakhir.<br/>
            - Penambahan menu <b>Info &amp; Riwayat Versi</b> di dalam aplikasi.<br/><br/>
            <b>• v1.1.x</b><br/>
            - Dukungan tautan publik OneDrive format baru (<code>1drv.ms/x/c/...</code>) tanpa login dan auto-increment versi build.<br/><br/>
            <b>• v1.0.0</b><br/>
            - Rilis awal: input link OneDrive, riwayat link bulanan, pemilih sheet, mode offline cache, dan filter status toko.
        """.trimIndent()

        val padding = (18 * resources.displayMetrics.density).toInt()
        val textView = TextView(this).apply {
            text = Html.fromHtml(htmlContent, Html.FROM_HTML_MODE_LEGACY)
            textSize = 13f
            setLineSpacing(4f, 1.15f)
            setPadding(padding, padding / 2, padding, padding / 2)
        }

        val scrollView = ScrollView(this).apply {
            addView(textView)
        }

        AlertDialog.Builder(this)
            .setTitle("Tentang & Riwayat Versi")
            .setView(scrollView)
            .setPositiveButton("Tutup", null)
            .show()
    }

    private fun saveUrlToHistory(url: String) {
        val rawJson = prefs.getString("url_history", "[]") ?: "[]"
        val arr = JSONArray(rawJson)
        val filteredList = mutableListOf<JSONObject>()

        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            if (obj.optString("url") != url) {
                filteredList.add(obj)
            }
        }

        val defaultLabel = SimpleDateFormat("MMMM yyyy", Locale("in", "ID")).format(Date())
        val newEntry = JSONObject().apply {
            put("label", "Jadwal $defaultLabel")
            put("url", url)
        }
        filteredList.add(0, newEntry)

        val newArr = JSONArray()
        filteredList.take(12).forEach { newArr.put(it) }
        prefs.edit().putString("url_history", newArr.toString()).apply()
    }

    private fun showHistoryDialog() {
        val rawJson = prefs.getString("url_history", "[]") ?: "[]"
        val arr = JSONArray(rawJson)
        if (arr.length() == 0) {
            Toast.makeText(this, "Belum ada riwayat link tersimpan", Toast.LENGTH_SHORT).show()
            return
        }

        val labels = Array(arr.length()) { i ->
            val obj = arr.getJSONObject(i)
            "${obj.getString("label")}\n${obj.getString("url")}"
        }

        AlertDialog.Builder(this)
            .setTitle("Pilih Riwayat Link OneDrive")
            .setItems(labels) { _, which ->
                val selectedUrl = arr.getJSONObject(which).getString("url")
                binding.etUrlOneDrive.setText(selectedUrl)
                fetchFromOneDrive(selectedUrl)
            }
            .setNeutralButton("Ubah Nama Label") { _, _ ->
                showRenameHistoryDialog(arr)
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun showRenameHistoryDialog(arr: JSONArray) {
        val firstObj = arr.getJSONObject(0)
        val input = EditText(this).apply {
            setText(firstObj.getString("label"))
        }
        AlertDialog.Builder(this)
            .setTitle("Ubah Nama Link Terakhir")
            .setView(input)
            .setPositiveButton("Simpan") { _, _ ->
                firstObj.put("label", input.text.toString().trim())
                prefs.edit().putString("url_history", arr.toString()).apply()
            }
            .setNegativeButton("Batal", null)
            .show()
    }
}
