package com.bep.tagihanrs.model

data class TagihanItem(
    val no: String,
    val isSuspended: Boolean,
    val upline: String,
    val id: String,
    val namaToko: String,
    val penjab: String,
    val jadwalRaw: String,
    val jadwalKode: String,
    val jadwalCatatan: String,
    val aktivitasTerakhir: String,
    val limit: Long,
    val saldo: Long
)

data class SheetInfo(
    val name: String,
    val targetPath: String
)

data class ParsedReport(
    val reportTitle: String,
    val items: List<TagihanItem>,
    val totalTagihan: Long
)
