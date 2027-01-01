package be.quivrmorphe.patches.quivr.widget

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.readXml
import app.morphe.patcher.patch.resourceFile
import app.morphe.patcher.patch.resourceXml
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import be.quivrmorphe.patches.shared.Constants.COMPATIBILITY_QUIVR
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import java.io.InputStream

private const val WIDGET_PKG = "be.quivrmorphe.extension.quivr.widget"
private const val HOOK_CLASS = "Lbe/quivrmorphe/extension/quivr/widget/QuivrWidgetHook;"
private const val PROVIDER_CLASS = "$WIDGET_PKG.StudentMenuWidgetProvider"
private const val SERVICE_CLASS = "$WIDGET_PKG.StudentMenuRemoteViewsService"
private const val CONFIG_ACTIVITY_CLASS = "$WIDGET_PKG.StudentMenuWidgetConfigActivity"
private const val RES_ROOT = "quivr/widget"

private val STATIC_RESOURCE_FILES = listOf(
    "res/xml/quivr_menu_widget_info.xml",
    "res/drawable/quivr_widget_background.xml",
    "res/drawable/quivr_widget_header_bg.xml",
    "res/drawable/quivr_widget_chip_bg.xml",
    "res/drawable/quivr_widget_item_bg.xml",
    "res/drawable/quivr_widget_item_fav_bg.xml",
    "res/drawable/quivr_widget_button_primary.xml",
    "res/drawable/quivr_widget_input_bg.xml",
    "res/drawable/quivr_widget_ic_refresh.xml",
    "res/drawable/quivr_widget_ic_settings.xml",
    "res/drawable/quivr_widget_ic_prev.xml",
    "res/drawable/quivr_widget_ic_next.xml",
    "res/drawable/quivr_widget_ic_star_filled.xml",
    "res/drawable/quivr_widget_ic_star_outline.xml",
    "res/layout/quivr_menu_widget.xml",
    "res/layout/quivr_menu_widget_item.xml",
    "res/layout/quivr_menu_widget_section_header.xml",
    "res/layout/quivr_menu_widget_config.xml",
    "res/layout/quivr_menu_widget_config_item.xml",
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
val studentMenuWidgetPatch = patch(
    name = "Student menu widget",
    description = "Adds an Android homescreen widget displaying daily student restaurant menus with a restaurant picker configuration screen.",
    default = true
) {
    compatibleWith(COMPATIBILITY_QUIVR)

    extendWith("extensions/quivr.mpe")

    execute {
        hookApplicationContext()
        hookOkHttpClientBuilder()
        copyWidgetResources()
        registerManifestComponents()
    }
}

private fun hookApplicationContext() {
    MainApplicationOnCreateFingerprint.method.addInstructions(
        0,
        """
            invoke-static { p0 }, $HOOK_CLASS->onApplicationCreate(Landroid/app/Application;)V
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
                invoke-static { v$register }, $HOOK_CLASS->attachInterceptor(Lokhttp3/OkHttpClient${'$'}Builder;)Lokhttp3/OkHttpClient${'$'}Builder;
                move-result-object v$register
            """
        )
    }
}

private fun copyWidgetResources() {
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
        ?: throw PatchException("Missing bundled widget resource: $path")
}

private fun registerManifestComponents() {
    resourceXml("AndroidManifest.xml").use { manifest ->
        val application = manifest.elements("application").firstOrNull()
            ?: throw PatchException("AndroidManifest.xml does not contain an <application> element.")

        if (application.elementByAttributeOrNull("android:name", PROVIDER_CLASS) == null) {
            application.appendChild("receiver") {
                setAttribute("android:name", PROVIDER_CLASS)
                setAttribute("android:exported", "true")
                setAttribute("android:label", "@string/quivr_menu_widget_label")

                appendChild("intent-filter") {
                    appendChild("action") {
                        setAttribute("android:name", "android.appwidget.action.APPWIDGET_UPDATE")
                    }
                    appendChild("action") {
                        setAttribute("android:name", "be.quivrmorphe.quivr.ACTION_WIDGET_REFRESH")
                    }
                    appendChild("action") {
                        setAttribute("android:name", "be.quivrmorphe.quivr.ACTION_WIDGET_PREV_DAY")
                    }
                    appendChild("action") {
                        setAttribute("android:name", "be.quivrmorphe.quivr.ACTION_WIDGET_NEXT_DAY")
                    }
                    appendChild("action") {
                        setAttribute("android:name", "be.quivrmorphe.quivr.ACTION_WIDGET_TODAY")
                    }
                    appendChild("action") {
                        setAttribute("android:name", "be.quivrmorphe.quivr.ACTION_WIDGET_ITEM_CLICK")
                    }
                }

                appendChild("meta-data") {
                    setAttribute("android:name", "android.appwidget.provider")
                    setAttribute("android:resource", "@xml/quivr_menu_widget_info")
                }
            }
        }

        if (application.elementByAttributeOrNull("android:name", SERVICE_CLASS) == null) {
            application.appendChild("service") {
                setAttribute("android:name", SERVICE_CLASS)
                setAttribute("android:exported", "true")
                setAttribute("android:permission", "android.permission.BIND_REMOTEVIEWS")
            }
        }

        if (application.elementByAttributeOrNull("android:name", CONFIG_ACTIVITY_CLASS) == null) {
            application.appendChild("activity") {
                setAttribute("android:name", CONFIG_ACTIVITY_CLASS)
                setAttribute("android:exported", "true")
                setAttribute("android:label", "@string/quivr_menu_widget_config_title")
                setAttribute("android:theme", "@style/QuivrWidgetConfigTheme")

                appendChild("intent-filter") {
                    appendChild("action") {
                        setAttribute("android:name", "android.appwidget.action.APPWIDGET_CONFIGURE")
                    }
                }
            }
        }
    }
}
