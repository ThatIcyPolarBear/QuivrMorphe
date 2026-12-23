extension {
    name = "extensions/quivr.mpe"
}

android {
    namespace = "be.quivrmorphe.extension.quivr"
}

dependencies {
    // Provided at runtime by Quivr (React Native OkHttpClient).
    compileOnly("com.squareup.okhttp3:okhttp:4.12.0")
}
