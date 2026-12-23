package be.quivrmorphe.patches.shared

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

object Constants {
    val COMPATIBILITY_QUIVR = Compatibility(
        name = "Quivr",
        packageName = "be.kulapp.mobile",
        apkFileType = ApkFileType.XAPK,
        appIconColor = 0x0056D6,
        targets = listOf(
            AppTarget(
                version = "9.2.3",
                minSdk = 29
            ),
            AppTarget(
                version = "9.2.1",
                minSdk = 24
            ),
            AppTarget(
                version = null,
                isExperimental = true,
                minSdk = 29
            )
        )
    )
}
