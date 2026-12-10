package com.logix727.visorwear.wear

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Latest viewfinder frame streamed from the phone (in-memory only). */
internal object WearViewfinderStore {
    private val _frame = MutableStateFlow<Bitmap?>(null)
    val frame: StateFlow<Bitmap?> = _frame.asStateFlow()

    private val _ended = MutableStateFlow(false)
    val ended: StateFlow<Boolean> = _ended.asStateFlow()

    fun onFrame(jpeg: ByteArray) {
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)?.let {
            _ended.value = false
            _frame.value = it
        }
    }

    fun onEnded() {
        _ended.value = true
    }

    fun reset() {
        _frame.value = null
        _ended.value = false
    }
}
