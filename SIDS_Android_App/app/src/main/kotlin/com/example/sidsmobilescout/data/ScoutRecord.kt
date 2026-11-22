package com.example.sidsmobilescout.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ScoutRecord(
    val id: String,
    val timestamp: String,
    val fieldName: String,
    val cropType: String,
    val primaryTaxon: String,
    val pestCount: Int,
    val severity: AdvisorySeverity,
    val prescribedAction: String,
    val isSynced: Boolean = false
)
