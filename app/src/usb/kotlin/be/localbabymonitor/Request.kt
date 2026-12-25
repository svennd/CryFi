package be.localbabymonitor
enum class Command { status, diagnostics, configure, pair, start, stop }
class Request(val nonce: String, val command: Command) {
    companion object {
        fun parse(text: String, now: Long): Request {
            require(text.length <= 96)
            val fields = text.trim().split(" ")
            require(fields.size == 4 && fields[0] == "1" && fields[1].matches(Regex("[a-f0-9]{32}")))
            require(fields[2].matches(Regex("[0-9]{10}")) && now - fields[2].toLong() in 0..15)
            return Request(fields[1], Command.valueOf(fields[3]))
        }
    }
}
