// Play Store and Universal proprietary Google dependencies.
// Excluded from F-Droid FOSS builds and stripped via `rm` in fdroiddata metadata.
dependencies {
    add("playstoreImplementation", "com.google.firebase:firebase-messaging-ktx:24.1.0")
    add("playstoreImplementation", "com.google.android.gms:play-services-auth:21.6.0")
    add("playstoreImplementation", "com.android.billingclient:billing-ktx:9.0.0")
    add("universalImplementation", "com.google.android.gms:play-services-auth:21.6.0")
    add("universalImplementation", "com.android.billingclient:billing-ktx:9.0.0")
}
