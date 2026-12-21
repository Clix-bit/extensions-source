import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "51吃瓜圖庫"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://51cg1.com"
        lang = "zh"
    }

    deeplink {
        path("/archives/.*")
    }
}
