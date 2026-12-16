package io.github.kwensiu.dpis.runtime.transport

import android.os.Process
import io.github.kwensiu.dpis.runtime.systemserver.PackageUidResolver

/** Only for app-process callers; system_server must pass the target user explicitly. */
object ProcessUser {
    fun currentUserId(): Int = checkNotNull(PackageUidResolver.userIdFromUid(Process.myUid())) {
        "Cannot resolve runtime process user"
    }
}
