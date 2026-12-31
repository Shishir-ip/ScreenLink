package com.shishir.screenlink.core

object Proto {
    const val PORT = 47821
    const val SERVICE_TYPE = "_screenlink._tcp."
    const val VERSION = 1

    const val TYPE_CONTROL: Byte = 0
    const val TYPE_VIDEO: Byte = 1
    const val TYPE_AUDIO: Byte = 2

    const val FLAG_KEYFRAME = 1
}
