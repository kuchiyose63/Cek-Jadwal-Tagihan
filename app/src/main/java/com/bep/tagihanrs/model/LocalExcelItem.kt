package com.bep.tagihanrs.model

data class LocalColumnValue(
    val header: String,
    val value: String
)

data class LocalExcelItem(
    val no: String,
    val id: String,
    val nama: String,
    val upline: String,
    val penjab: String,
    val phone: String,
    val senderType: String, // "WA", "TELE", atau "LAINNYA"
    val status: String,
    val jadwal: String,
    val limit: Long,
    val hasLimit: Boolean,
    val tanggal: String,
    val nominal: Long,
    val hasNominal: Boolean,
    val saldoAkhir: Long = 0L,
    val hasSaldoAkhir: Boolean = false,
    val extraDetails: List<LocalColumnValue>,
    val searchBlob: String
)

data class LocalParsedSheet(
    val title: String,
    val items: List<LocalExcelItem>,
    val totalNominal: Long,
    val hasNominalData: Boolean
)
