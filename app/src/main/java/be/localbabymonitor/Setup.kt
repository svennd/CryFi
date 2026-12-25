package be.localbabymonitor

enum class Role { BABY, PARENT }

data class Setup(val role: Role? = null) {
    fun choose(role: Role) = Setup(role)
    fun reset() = Setup()
}
