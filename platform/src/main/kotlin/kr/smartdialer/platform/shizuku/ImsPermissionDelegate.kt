package kr.smartdialer.platform.shizuku

/** Android releases expose either a UID-scoped revoke or the older no-argument revoke. */
object ImsPermissionDelegate {
    fun revoke(manager: Any, uid: Int) {
        require(uid >= 0) { "IMS permission delegate UID required" }
        val method = try {
            manager.javaClass.getMethod("stopDelegateShellPermissionIdentity", Int::class.javaPrimitiveType)
        } catch (_: NoSuchMethodException) {
            manager.javaClass.getMethod("stopDelegateShellPermissionIdentity")
        }
        method.isAccessible = true
        if (method.parameterCount == 1) method.invoke(manager, uid) else method.invoke(manager)
    }
}
