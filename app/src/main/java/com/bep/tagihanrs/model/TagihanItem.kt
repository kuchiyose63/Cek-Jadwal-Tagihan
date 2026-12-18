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
    val saldo: Long,
    val keterangan: String = "",
    val keteranganTelp: String = ""
)

data class SheetInfo(
    val name: String,
    val targetPath: String
)

data class ParsedReport(
    val jadwalTitle: String,
    val jadwalItems: List<TagihanItem>,
    val jadwalTotal: Long,
    val belumTuntasTitle: String,
    val belumTuntasItems: List<TagihanItem>,
    val belumTuntasTotal: Long
)
