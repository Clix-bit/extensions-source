import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Cg51Gallery"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        name = "51吃瓜圖庫"
        lang = "zh"
        baseUrl {
            mirrors(
                "https://51cg1.com",
            )
        }
    }
}

