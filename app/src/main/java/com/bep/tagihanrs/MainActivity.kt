package com.bep.tagihanrs

import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.bep.tagihanrs.databinding.ActivityMainBinding
import com.bep.tagihanrs.model.SheetInfo
import com.bep.tagihanrs.model.TagihanItem
import com.bep.tagihanrs.ui.TagihanAdapter
import com.bep.tagihanrs.util.OneDriveHelper
import com.bep.tagihanrs.util.XlsxParser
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
    private var allItems: List<TagihanItem> = emptyList()
    private var rawTotalTagihan: Long = 0L

    private val prefs by lazy { getSharedPreferences("cek_jadwal_tagihan_prefs", Context.MODE_PRIVATE) }
    private val cachedExcelFile by lazy { File(filesDir, "cached_tagihan.xlsx") }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupRecyclerView()
        setupListeners()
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

        binding.spinnerSheet.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val selectedSheet = availableSheets.getOrNull(position) ?: return
                prefs.edit().putString("last_sheet_name", selectedSheet.name).apply()
                loadSheetFromCache(selectedSheet)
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
            parseAvailableSheets()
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
                parseAvailableSheets()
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

    private fun parseAvailableSheets() {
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
                binding.spinnerSheet.adapter = spinnerAdapter

                val savedSheet = prefs.getString("last_sheet_name", null)
                val targetIndex = sheets.indexOfFirst { it.name == savedSheet }.let { if (it >= 0) it else 0 }
                if (sheets.isNotEmpty()) {
                    binding.spinnerSheet.setSelection(targetIndex)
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
                binding.tvReportTitle.text = report.reportTitle
                allItems = report.items
                rawTotalTagihan = report.totalTagihan
                applyFilter()
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Gagal memproses sheet: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun applyFilter() {
        val query = binding.etSearch.text.toString().trim().lowercase()
        val checkedChipId = binding.chipGroupFilter.checkedChipId

        val filtered = allItems.filter { item ->
            val matchQuery = query.isEmpty() ||
                item.namaToko.lowercase().contains(query) ||
                item.id.lowercase().contains(query) ||
                item.penjab.lowercase().contains(query)

            val matchChip = when (checkedChipId) {
                R.id.chipSus -> item.isSuspended
                R.id.chipNote -> item.jadwalCatatan.isNotBlank()
                R.id.chipLimitZero -> item.limit == 0L
                else -> true
            }

            matchQuery && matchChip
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
