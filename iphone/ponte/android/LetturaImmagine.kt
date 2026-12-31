package com.google.mlkit.vision.common

class InputImage private constructor(internal val bitmap: android.graphics.Bitmap) { companion object { fun fromBitmap(b: android.graphics.Bitmap, turn: Int) = InputImage(b) } }
