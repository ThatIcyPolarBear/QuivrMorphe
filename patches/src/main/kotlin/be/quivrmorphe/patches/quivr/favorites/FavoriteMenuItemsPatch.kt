package be.quivrmorphe.patches.quivr.favorites

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.readXml
import app.morphe.patcher.patch.resourceFile
import app.morphe.patcher.patch.resourceXml
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import be.quivrmorphe.patches.quivr.widget.MainApplicationOnCreateFingerprint
import be.quivrmorphe.patches.quivr.widget.OkHttpClientBuilderFingerprint
import be.quivrmorphe.patches.quivr.widget.OkHttpClientBuilderWithContextFingerprint
import be.quivrmorphe.patches.shared.Constants.COMPATIBILITY_QUIVR
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import java.io.InputStream

private const val FAV_PKG = "be.quivrmorphe.extension.quivr.favorites"
private const val FAV_HOOK_CLASS = "Lbe/quivrmorphe/extension/quivr/favorites/QuivrFavoriteHook;"
private const val WIDGET_HOOK_CLASS = "Lbe/quivrmorphe/extension/quivr/widget/QuivrWidgetHook;"
private const val SETTINGS_ACTIVITY_CLASS = "$FAV_PKG.FavoriteDishesActivity"
private const val CHECK_JOB_SERVICE_CLASS = "$FAV_PKG.FavoriteDishCheckJobService"
private const val ACTION_RECEIVER_CLASS = "$FAV_PKG.FavoriteDishActionReceiver"
private const val RES_ROOT = "quivr/favorites"

private val STATIC_RESOURCE_FILES = listOf(
    "res/drawable/quivr_fav_card_bg.xml",
    "res/drawable/quivr_fav_chip_bg.xml",
    "res/drawable/quivr_fav_input_bg.xml",
    "res/drawable/quivr_fav_button_primary.xml",
    "res/drawable/quivr_fav_banner_bg.xml",
    "res/drawable/quivr_fav_ic_star_filled.xml",
    "res/drawable/quivr_fav_ic_notification.xml",
    "res/drawable/quivr_fav_ic_remove.xml",
    "res/layout/quivr_fav_dishes_activity.xml",
    "res/layout/quivr_fav_dish_item.xml",
)

private val VALUES_RESOURCE_FILES = listOf(
    "res/values/colors.xml",
    "res/values-night/colors.xml",
    "res/values/styles.xml",
    "res/values-night/styles.xml",
    "res/values/strings.xml",
    "res/values-nl/strings.xml",
)

@Suppress("unused")
val favoriteMenuItemsPatch = patch(
    name = "Favorite menu items",
    description = "Allows favoriting menu items in both the Quivr app and the student menu widget, highlights and pins them to the top of the menu, and pushes a toggleable notification when your favorite restaurant serves a favorited dish today.",
    default = true
) {
    compatibleWith(COMPATIBILITY_QUIVR)

    extendWith("extensions/quivr.mpe")

    execute {
        hookApplicationContext()
        hookOkHttpClientBuilder()
        copyFavoriteResources()
        registerManifestComponents()
    }
}

private fun hookApplicationContext() {
    MainApplicationOnCreateFingerprint.method.addInstructions(
        0,
        """
            invoke-static { p0 }, $FAV_HOOK_CLASS->onApplicationCreate(Landroid/app/Application;)V
        """
    )
}

private fun hookOkHttpClientBuilder() {
    var hooked = false
    OkHttpClientBuilderFingerprint.methodOrNull?.let {
        injectInterceptorBeforeReturn(it)
        hooked = true
    }
    OkHttpClientBuilderWithContextFingerprint.methodOrNull?.let {
        injectInterceptorBeforeReturn(it)
        hooked = true
    }
    if (!hooked) {
        throw PatchException("Could not find OkHttpClientProvider.createClientBuilder to hook.")
    }
}

private fun injectInterceptorBeforeReturn(method: MutableMethod) {
    val returnIndices = method.instructions
        .withIndex()
        .filter { it.value.opcode == Opcode.RETURN_OBJECT }
        .map { it.index }
        .reversed()

    if (returnIndices.isEmpty()) {
        throw PatchException("No return-object instruction found in ${method.definingClass}->${method.name}")
    }

    for (index in returnIndices) {
        val register = (method.instructions[index] as OneRegisterInstruction).registerA
        method.addInstructions(
            index,
            """
                invoke-static { v$register }, $WIDGET_HOOK_CLASS->attachInterceptor(Lokhttp3/OkHttpClient${'$'}Builder;)Lokhttp3/OkHttpClient${'$'}Builder;
                move-result-object v$register
            """
        )
    }
}

private fun copyFavoriteResources() {
    val classLoader = object {}.javaClass.classLoader

    for (relativePath in STATIC_RESOURCE_FILES) {
        val stream = openBundledResource(classLoader, "$RES_ROOT/$relativePath")
        val target = resourceFile(relativePath, copy = false)
        target.parentFile?.mkdirs()
        stream.use { input ->
            target.outputStream().use { output ->
                input.copyTo(output)
            }
        }
    }

    for (relativePath in VALUES_RESOURCE_FILES) {
        val stream = openBundledResource(classLoader, "$RES_ROOT/$relativePath")
        readXml(stream).use { source ->
            resourceXml(relativePath, copy = false).use { target ->
                source.root.children.forEach { child ->
                    target.root.appendCopy(child)
                }
            }
        }
    }
}

private fun openBundledResource(classLoader: ClassLoader, path: String): InputStream {
    return classLoader.getResourceAsStream(path)
        ?: throw PatchException("Missing bundled favorite menu items resource: $path")
}

private fun registerManifestComponents() {
    resourceXml("AndroidManifest.xml").use { manifest ->
        val root = manifest.root
        for (permissionName in listOf(
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.RECEIVE_BOOT_COMPLETED",
        )) {
            if (root.elementByAttributeOrNull("android:name", permissionName) == null) {
                root.appendChild("uses-permission") {
                    setAttribute("android:name", permissionName)
                }
            }
        }

        val application = manifest.elements("application").firstOrNull()
            ?: throw PatchException("AndroidManifest.xml does not contain an <application> element.")

        if (application.elementByAttributeOrNull("android:name", SETTINGS_ACTIVITY_CLASS) == null) {
            application.appendChild("activity") {
                setAttribute("android:name", SETTINGS_ACTIVITY_CLASS)
                setAttribute("android:exported", "true")
                setAttribute("android:label", "@string/quivr_fav_activity_title")
                setAttribute("android:theme", "@style/QuivrFavTheme")
            }
        }

        if (application.elementByAttributeOrNull("android:name", CHECK_JOB_SERVICE_CLASS) == null) {
            application.appendChild("service") {
                setAttribute("android:name", CHECK_JOB_SERVICE_CLASS)
                setAttribute("android:exported", "false")
                setAttribute("android:permission", "android.permission.BIND_JOB_SERVICE")
            }
        }

        if (application.elementByAttributeOrNull("android:name", ACTION_RECEIVER_CLASS) == null) {
            application.appendChild("receiver") {
                setAttribute("android:name", ACTION_RECEIVER_CLASS)
                setAttribute("android:exported", "false")

                appendChild("intent-filter") {
                    appendChild("action") {
                        setAttribute("android:name", "be.quivrmorphe.quivr.ACTION_DISABLE_FAV_DISH_NOTIFICATIONS")
                    }
                    appendChild("action") {
                        setAttribute("android:name", "android.intent.action.BOOT_COMPLETED")
                    }
                    appendChild("action") {
                        setAttribute("android:name", "android.intent.action.MY_PACKAGE_REPLACED")
                    }
                }
            }
        }
    }
}
