package be.quivrmorphe.patches.quivr.widget

import app.morphe.patcher.Fingerprint

object MainApplicationOnCreateFingerprint : Fingerprint(
    definingClass = "Lbe/kulapp/mobile/MainApplication;",
    name = "onCreate",
    isStatic = false,
    returnType = "V",
    parameters = emptyList(),
)

object OkHttpClientBuilderFingerprint : Fingerprint(
    definingClass = "Lcom/facebook/react/modules/network/OkHttpClientProvider;",
    name = "createClientBuilder",
    isStatic = true,
    returnType = "Lokhttp3/OkHttpClient\$Builder;",
    parameters = emptyList(),
)

object OkHttpClientBuilderWithContextFingerprint : Fingerprint(
    definingClass = "Lcom/facebook/react/modules/network/OkHttpClientProvider;",
    name = "createClientBuilder",
    isStatic = true,
    returnType = "Lokhttp3/OkHttpClient\$Builder;",
    parameters = listOf("Landroid/content/Context;", "I"),
)
