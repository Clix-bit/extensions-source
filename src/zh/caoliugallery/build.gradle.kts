
import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "CaoliuGallery"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        name = "草榴圖庫"
        lang = "zh"
        baseUrl {
            mirrors(
                "https://ch.86m8q6.vip",
            )
        }
    }
}
