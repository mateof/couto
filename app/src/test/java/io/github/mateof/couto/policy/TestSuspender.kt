package io.github.mateof.couto.policy

class TestSuspender(vararg suspended: String) : AppSuspender {
    val byCouto = suspended.toMutableSet()
    val byOthers = mutableSetOf<String>()
    val refused = mutableSetOf<String>()
    var failure: RuntimeException? = null
    val calls = mutableListOf<Pair<Set<String>, Boolean>>()

    override fun suspended(): Set<String> = byCouto + byOthers

    override fun isSuspended(app: String): Boolean = app in suspended()

    override fun setSuspended(apps: Set<String>, isSuspended: Boolean): Set<String> {
        if (apps.isEmpty()) return emptySet()
        failure?.let { throw it }
        calls += apps to isSuspended
        val accepted = apps - refused
        if (isSuspended) byCouto += accepted else byCouto -= accepted
        return apps - accepted
    }
}
