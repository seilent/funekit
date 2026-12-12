package net.seilent.funekit.drive

import androidx.compose.ui.geometry.Rect

class DriveNode(val id: String, val text: String, val value: String?, val state: Map<String, String>, val rect: Rect?)

class DriveLine(val text: String, val mixed: Boolean, val value: String = "")

class DriveSheet(
    val shown: Boolean,
    val title: String,
    val items: List<String>,
    val lines: List<DriveLine>,
    val values: List<String>,
    val focus: Int,
)
