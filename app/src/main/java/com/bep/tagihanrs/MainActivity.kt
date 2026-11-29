package com.bep.tagihanrs

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.bep.tagihanrs.databinding.ActivityMainBinding
import com.bep.tagihanrs.model.LocalExcelItem
import com.bep.tagihanrs.model.LocalParsedSheet
import com.bep.tagihanrs.model.ParsedReport
import com.bep.tagihanrs.model.SheetInfo
import com.bep.tagihanrs.model.TagihanItem
import com.bep.tagihanrs.ui.LocalExcelAdapter
import com.bep.tagihanrs.ui.TagihanAdapter
import com.bep.tagihanrs.util.LocalXlsxParser
import com.bep.tagihanrs.util.OneDriveHelper
import com.bep.tagihanrs.util.XlsxParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val tagihanAdapter = TagihanAdapter()
    private val localAdapter = LocalExcelAdapter()
    private val numberFormat = NumberFormat.getNumberInstance(Locale("in", "ID"))

    // 0 = Jadwal (OneDrive), 1 = Belum Tuntas (OneDrive), 2 = Data All RS, 3 = Histori Depo, 4 = No. Pengirim
    private var activeMenuIndex: Int = 0

    // State OneDrive
    private var availableSheets: List<SheetInfo> = emptyList()
    private var currentReport: ParsedReport? = null
    private var allTagihanItems: List<TagihanItem> = emptyList()
    private var rawTotalTagihan: Long = 0L

    // State Excel Lokal (per menu 2, 3, 4)
    private val localSheetsMap = mutableMapOf<Int, List<SheetInfo>>()
    private val localParsedMap = mutableMapOf<Int, LocalParsedSheet>()
    private var currentLocalItems: List<LocalExcelItem> = emptyList()

    private var penjabOptions: List<String> = listOf("Semua Sales")
    private var ignoreSheetSelection = false
    private var ignoreLocalSheetSelection = false
    private var ignorePenjabSelection = false

    private val prefs by lazy { getSharedPreferences("cek_jadwal_tagihan_prefs", Context.MODE_PRIVATE) }
    private val cachedOneDriveFile by lazy { File(filesDir, "cached_tagihan.xlsx") }

    private val excelPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null && activeMenuIndex in 2..4) {
            importLocalExcelUri(uri, activeMenuIndex)
        }
    }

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
        binding.recyclerView.adapter = tagihanAdapter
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

        binding.btnImportExcel.setOnClickListener {
            excelPickerLauncher.launch(
                arrayOf(
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    "application/vnd.ms-excel",
                    "*/*"
                )
            )
        }

        binding.swipeRefresh.setOnRefreshListener {
            if (activeMenuIndex in 0..1) {
                val url = binding.etUrlOneDrive.text.toString().trim()
                if (url.isNotBlank()) {
                    fetchFromOneDrive(url)
                } else {
                    binding.swipeRefresh.isRefreshing = false
                }
            } else {
                binding.swipeRefresh.isRefreshing = false
                Toast.makeText(this, "Gunakan tombol Import Excel untuk memperbarui data ini", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnHistory.setOnClickListener {
            showHistoryDialog()
        }

        binding.btnAbout.setOnClickListener {
            showAboutAndChangelogDialog()
        }

        binding.bottomNav.setOnItemSelectedListener { item ->
            val newIndex = when (item.itemId) {
                R.id.nav_jadwal -> 0
                R.id.nav_belum_tuntas -> 1
                R.id.nav_all_rs -> 2
                R.id.nav_histori_depo -> 3
                R.id.nav_no_pengirim -> 4
                else -> 0
            }
            if (newIndex != activeMenuIndex) {
                activeMenuIndex = newIndex
                switchMenuView()
            }
            true
        }

        binding.spinnerSheet.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (ignoreSheetSelection) {
                    ignoreSheetSelection = false
                    return
                }
                val selectedSheet = availableSheets.getOrNull(position) ?: return
                prefs.edit().putString("last_sheet_name", selectedSheet.name).apply()
                loadOneDriveSheetFromCache(selectedSheet)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        binding.spinnerLocalSheet.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (ignoreLocalSheetSelection) {
                    ignoreLocalSheetSelection = false
                    return
                }
                val menuIdx = activeMenuIndex
                val selectedSheet = localSheetsMap[menuIdx]?.getOrNull(position) ?: return
                prefs.edit().putString("local_sheet_$menuIdx", selectedSheet.name).apply()
                loadLocalSheetFromCache(menuIdx, selectedSheet)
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

        if (cachedOneDriveFile.exists()) {
            val lastSync = prefs.getString("last_sync_time", "-").orEmpty()
            binding.tvLastSync.text = "Mode Offline Cache • Terakhir update: $lastSync"
            parseOneDriveSheets(selectLastSheet = false)
        }
    }

    private fun getLocalExcelFile(menuIndex: Int): File {
        return File(filesDir, "local_excel_$menuIndex.xlsx")
    }

    private fun switchMenuView() {
        val isOneDriveMode = activeMenuIndex in 0..1

        binding.layoutOneDriveControls.visibility = if (isOneDriveMode) View.VISIBLE else View.GONE
        binding.layoutLocalControls.visibility = if (isOneDriveMode) View.GONE else View.VISIBLE
        binding.swipeRefresh.isEnabled = isOneDriveMode

        if (isOneDriveMode) {
            binding.recyclerView.adapter = tagihanAdapter
            binding.scrollChips.visibility = View.VISIBLE
            binding.chipSus.visibility = if (activeMenuIndex == 0) View.VISIBLE else View.GONE
            if (activeMenuIndex == 1 && binding.chipGroupFilter.checkedChipId == R.id.chipSus) {
                binding.chipAll.isChecked = true
            }

            val lastSync = prefs.getString("last_sync_time", "-").orEmpty()
            binding.tvLastSync.text = if (cachedOneDriveFile.exists()) {
                "Sumber: OneDrive • Update: $lastSync"
            } else {
                "Status: Menunggu link OneDrive"
            }
            refreshOneDriveDisplay()
        } else {
            binding.recyclerView.adapter = localAdapter
            binding.scrollChips.visibility = View.GONE
            refreshLocalExcelDisplay(activeMenuIndex)
        }
    }

    // ==========================================
    // BAGIAN 1: ONEDRIVE (JADWAL & BELUM TUNTAS)
    // ==========================================

    private fun fetchFromOneDrive(url: String) {
        binding.swipeRefresh.isRefreshing = true
        binding.btnFetch.isEnabled = false

        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    OneDriveHelper.downloadXlsxFile(url, cachedOneDriveFile)
                }

                val nowStr = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())
                prefs.edit()
                    .putString("last_url", url)
                    .putString("last_sync_time", nowStr)
                    .apply()

                saveUrlToHistory(url)
                binding.tvLastSync.text = "Sumber: OneDrive • Update: $nowStr"
                parseOneDriveSheets(selectLastSheet = true)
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

    private fun parseOneDriveSheets(selectLastSheet: Boolean) {
        lifecycleScope.launch {
            try {
                val sheets = withContext(Dispatchers.IO) {
                    XlsxParser.getSheets(cachedOneDriveFile)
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
                    loadOneDriveSheetFromCache(targetSheet)
                }
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Error membaca sheet: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun loadOneDriveSheetFromCache(sheet: SheetInfo) {
        lifecycleScope.launch {
            try {
                val report = withContext(Dispatchers.IO) {
                    XlsxParser.parseSheet(cachedOneDriveFile, sheet)
                }
                currentReport = report
                binding.bottomNav.getOrCreateBadge(R.id.nav_jadwal).apply {
                    number = report.jadwalItems.size
                    isVisible = report.jadwalItems.isNotEmpty()
                }
                binding.bottomNav.getOrCreateBadge(R.id.nav_belum_tuntas).apply {
                    number = report.belumTuntasItems.size
                    isVisible = report.belumTuntasItems.isNotEmpty()
                }
                if (activeMenuIndex in 0..1) {
                    refreshOneDriveDisplay()
                }
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Gagal memproses sheet: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun refreshOneDriveDisplay() {
        val report = currentReport
        if (report == null) {
            binding.tvReportTitle.text = if (activeMenuIndex == 0) "JADWAL TAGIHAN" else "BELUM TUNTAS"
            allTagihanItems = emptyList()
            rawTotalTagihan = 0L
            updatePenjabSpinner(emptyList())
            applyFilter()
            return
        }

        if (activeMenuIndex == 0) {
            binding.tvReportTitle.text = report.jadwalTitle
            allTagihanItems = report.jadwalItems
            rawTotalTagihan = report.jadwalTotal
        } else {
            binding.tvReportTitle.text = report.belumTuntasTitle
            allTagihanItems = report.belumTuntasItems
            rawTotalTagihan = report.belumTuntasTotal
        }

        updatePenjabSpinner(allTagihanItems.map { it.penjab })
        applyFilter()
    }

    // ==========================================
    // BAGIAN 2: IMPORT EXCEL LOKAL (ALL RS, DEPO, NO. PENGIRIM)
    // ==========================================

    private fun importLocalExcelUri(uri: Uri, menuIndex: Int) {
        lifecycleScope.launch {
            try {
                val fileName = getFileNameFromUri(uri)
                val destFile = getLocalExcelFile(menuIndex)

                withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(destFile).use { output ->
                            input.copyTo(output)
                        }
                    } ?: throw IllegalStateException("Tidak dapat membuka file Excel yang dipilih.")
                }

                val nowStr = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())
                prefs.edit()
                    .putString("local_file_name_$menuIndex", fileName)
                    .putString("local_import_time_$menuIndex", nowStr)
                    .apply()

                localSheetsMap.remove(menuIndex)
                localParsedMap.remove(menuIndex)

                refreshLocalExcelDisplay(menuIndex)
                Toast.makeText(this@MainActivity, "Berhasil impor $fileName", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Gagal impor Excel: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun refreshLocalExcelDisplay(menuIndex: Int) {
        val file = getLocalExcelFile(menuIndex)
        val defaultTitle = when (menuIndex) {
            2 -> "DATA ALL RESELLER"
            3 -> "HISTORI DEPOSIT"
            4 -> "NO. TELP / PENGIRIM"
            else -> "DATA EXCEL"
        }

        if (!file.exists()) {
            binding.tvLocalFileInfo.text = "Belum ada file Excel diimpor"
            binding.spinnerLocalSheet.adapter = null
            binding.tvReportTitle.text = defaultTitle
            binding.tvTotalTagihan.text = "Rp 0"
            binding.tvTotalToko.text = "0 Data"
            binding.tvLastSync.text = "Tekan tombol Import Excel (.xlsx) di atas"
            currentLocalItems = emptyList()
            updatePenjabSpinner(emptyList())
            applyFilter()
            return
        }

        val fileName = prefs.getString("local_file_name_$menuIndex", "data.xlsx").orEmpty()
        val importTime = prefs.getString("local_import_time_$menuIndex", "-").orEmpty()
        binding.tvLocalFileInfo.text = "$fileName\nImpor: $importTime"
        binding.tvLastSync.text = "Sumber: Excel Lokal ($fileName)"

        lifecycleScope.launch {
            try {
                val sheets = localSheetsMap[menuIndex] ?: withContext(Dispatchers.IO) {
                    LocalXlsxParser.getSheets(file)
                }.also { localSheetsMap[menuIndex] = it }

                val spinnerAdapter = ArrayAdapter(
                    this@MainActivity,
                    android.R.layout.simple_spinner_item,
                    sheets.map { it.name }
                ).apply {
                    setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                }

                ignoreLocalSheetSelection = true
                binding.spinnerLocalSheet.adapter = spinnerAdapter

                if (sheets.isNotEmpty()) {
                    val savedSheet = prefs.getString("local_sheet_$menuIndex", null)
                    val targetIndex = sheets.indexOfFirst { it.name == savedSheet }
                        .let { if (it >= 0) it else findBestSheetIndex(sheets, menuIndex) }

                    val targetSheet = sheets[targetIndex]
                    prefs.edit().putString("local_sheet_$menuIndex", targetSheet.name).apply()
                    binding.spinnerLocalSheet.setSelection(targetIndex, false)
                    loadLocalSheetFromCache(menuIndex, targetSheet)
                }
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Gagal membaca file Excel: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun findBestSheetIndex(sheets: List<SheetInfo>, menuIndex: Int): Int {
        val keywords = when (menuIndex) {
            2 -> listOf("ALL RS", "ALL", "RESELLER", "RS", "DATA")
            3 -> listOf("DEPO", "DEPOSIT", "HISTORI", "MUTASI", "TIKET")
            4 -> listOf("PENGIRIM", "TELP", "HP", "NOMOR", "SENDER")
            else -> emptyList()
        }
        for (kw in keywords) {
            val idx = sheets.indexOfFirst { it.name.contains(kw, ignoreCase = true) }
            if (idx >= 0) return idx
        }
        return 0
    }

    private fun loadLocalSheetFromCache(menuIndex: Int, sheet: SheetInfo) {
        val file = getLocalExcelFile(menuIndex)
        if (!file.exists()) return

        lifecycleScope.launch {
            try {
                val parsed = withContext(Dispatchers.IO) {
                    LocalXlsxParser.parseSheet(file, sheet, menuIndex)
                }
                localParsedMap[menuIndex] = parsed

                if (activeMenuIndex == menuIndex) {
                    binding.tvReportTitle.text = parsed.title
                    currentLocalItems = parsed.items
                    updatePenjabSpinner(parsed.items.map { it.penjab })
                    applyFilter()
                }
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Gagal memproses sheet: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun getFileNameFromUri(uri: Uri): String {
        var name = "file_excel.xlsx"
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIdx >= 0 && cursor.moveToFirst()) {
                name = cursor.getString(nameIdx) ?: name
            }
        }
        return name
    }

    // ==========================================
    // FILTER & PENCARIAN BERSAMA
    // ==========================================

    private fun updatePenjabSpinner(penjabList: List<String>) {
        val previousSelected = penjabOptions.getOrNull(binding.spinnerPenjab.selectedItemPosition)
        val distinctSales = penjabList
            .map { it.trim() }
            .filter { name ->
                name.isNotBlank() && name != "-" && name.any { it.isLetter() }
            }
            .distinct()
            .sorted()

        // Sembunyikan dropdown sales jika sheet yang diimpor memang tidak memiliki kolom sales
        binding.layoutPenjabSpinner.visibility = if (distinctSales.isEmpty()) View.GONE else View.VISIBLE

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
        val selectedPenjabPos = binding.spinnerPenjab.selectedItemPosition
        val selectedPenjab = if (binding.layoutPenjabSpinner.visibility == View.VISIBLE && selectedPenjabPos > 0) {
            penjabOptions.getOrNull(selectedPenjabPos)
        } else {
            null
        }

        if (activeMenuIndex in 0..1) {
            val checkedChipId = binding.chipGroupFilter.checkedChipId
            val filtered = allTagihanItems.filter { item ->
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

            tagihanAdapter.submitList(filtered)

            val displayTotal = if (filtered.size == allTagihanItems.size) {
                rawTotalTagihan
            } else {
                filtered.sumOf { it.saldo }
            }

            binding.tvTotalTagihan.text = "Rp ${numberFormat.format(displayTotal)}"
            binding.tvTotalToko.text = "${filtered.size} Toko"
            binding.tvEmptyState.text = "Belum ada data tagihan.\nTempel link OneDrive di atas lalu tekan Ambil."
            binding.tvEmptyState.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        } else {
            val filtered = currentLocalItems.filter { item ->
                val matchPenjab = selectedPenjab == null ||
                    item.penjab.trim().equals(selectedPenjab, ignoreCase = true)

                val matchQuery = query.isEmpty() || item.searchBlob.contains(query)

                matchPenjab && matchQuery
            }

            val amountLabel = when (activeMenuIndex) {
                2 -> "SALDO RS"
                3 -> "NOMINAL DEPOSIT"
                else -> "NOMINAL"
            }

            localAdapter.submitList(filtered, amountLabel)

            val parsed = localParsedMap[activeMenuIndex]
            val unitLabel = when (activeMenuIndex) {
                2 -> "RS"
                3 -> "Depo"
                4 -> "Nomor"
                else -> "Data"
            }

            if (parsed != null && parsed.hasNominalData) {
                val totalVal = filtered.sumOf { it.nominal }
                binding.tvTotalTagihan.text = "Rp ${numberFormat.format(totalVal)}"
            } else {
                binding.tvTotalTagihan.text = "${filtered.size} $unitLabel"
            }

            binding.tvTotalToko.text = "${filtered.size} $unitLabel"
            binding.tvEmptyState.text = "Belum ada data.\nTekan tombol Import Excel (.xlsx) di atas untuk memuat data."
            binding.tvEmptyState.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    // ==========================================
    // DIALOG RIWAYAT LINK & INFO VERSI
    // ==========================================

    private fun showAboutAndChangelogDialog() {
        val htmlContent = """
            <b>Cek Jadwal Tagihan</b><br/>
            Versi: <b>v${BuildConfig.VERSION_NAME}</b> (Build #${BuildConfig.VERSION_CODE})<br/><br/>
            <b>Tentang Aplikasi:</b><br/>
            Aplikasi pemantau jadwal penagihan &amp; belum tuntas dari tautan publik OneDrive, dilengkapi menu import Excel lokal untuk Data All RS, Histori Deposit, dan Daftar No. Telp / Pengirim.<br/><br/>
            <b>Riwayat Versi (Changelog):</b><br/><br/>
            <b>• v1.4.x (Terbaru)</b><br/>
            - Navigasi bawah (Bottom Navigation) dengan 5 menu: <b>Jadwal</b>, <b>Belum Tuntas</b>, <b>Data All RS</b>, <b>Histori Depo</b>, dan <b>No. Pengirim</b>.<br/>
            - Fitur <b>Import Excel (.xlsx) Lokal</b> terpisah dari OneDrive untuk menu Data All RS, Histori Depo, dan No. Pengirim.<br/>
            - Tombol cepat <b>Salin</b> dan <b>Chat WA</b> langsung pada nomor telepon/pengirim.<br/><br/>
            <b>• v1.3.x</b><br/>
            - Pemisahan tab <b>Jadwal</b> dan <b>Belum Tuntas</b> dari sheet OneDrive.<br/><br/>
            <b>• v1.2.x</b><br/>
            - Pembacaan multi-tabel sales, filter Sales/Penjab, dan menu Info versi.<br/><br/>
            <b>• v1.1.x &amp; v1.0.0</b><br/>
            - Dukungan link OneDrive format baru tanpa login, auto-increment build, riwayat link, dan mode offline cache.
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
