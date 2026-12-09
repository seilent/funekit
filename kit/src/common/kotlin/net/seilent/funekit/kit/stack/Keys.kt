package net.seilent.funekit.kit.stack

object TouchAction {
    const val DOWN = 0
    const val UP = 1
    const val CANCEL = 3
}

object KeyAction {
    const val DOWN = 0
    const val UP = 1
}

object KeyCode {
    const val DPAD_UP = 19
    const val DPAD_DOWN = 20
    const val DPAD_LEFT = 21
    const val DPAD_RIGHT = 22
    const val DPAD_CENTER = 23
    const val VOLUME_UP = 24
    const val VOLUME_DOWN = 25
    const val ENTER = 66
    const val HEADSETHOOK = 79
    const val MEDIA_PLAY_PAUSE = 85
    const val MEDIA_NEXT = 87
    const val MEDIA_PREVIOUS = 88
    const val MEDIA_REWIND = 89
    const val MEDIA_FAST_FORWARD = 90
    const val MEDIA_PLAY = 126
    const val MEDIA_PAUSE = 127
    const val VOLUME_MUTE = 164
}

class KeyPress(val code: Int, val action: Int, val repeat: Int, val canceled: Boolean)
