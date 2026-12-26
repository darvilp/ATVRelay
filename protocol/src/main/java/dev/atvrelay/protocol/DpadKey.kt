package dev.atvrelay.protocol

/** Only these six actions cross the wire. Android key codes stay on the TV. */
enum class DpadKey(val wire: String) {
    UP("up"), DOWN("down"), LEFT("left"), RIGHT("right"), OK("ok"), BACK("back")
}
