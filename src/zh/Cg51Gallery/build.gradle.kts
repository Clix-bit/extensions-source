plugins {
    id("com.android.application")
    id("kotlin-android")
}

ext {
    set("extName", "51吃瓜圖庫")
    set("extClass", ".Cg51Gallery")
    set("extVersionCode", 1)
    set("isNsfw", true)
}

apply(from = "$rootDir/common.gradle")
