//! 独立发布源、兼容性、版本比较和下载前的空间检查。
package app.qingjian.inputmethod.update

import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateReleaseTest {
    private fun release(
        pkg: String = UpdateRelease.PACKAGE,
        version: String = "0.4.10",
        code: Int = 410,
        file: String = "qingjian-0.4.10-arm64.apk",
        bytes: Long = 80000000,
        sha: String = "a".repeat(64),
        sdk: Int = 36,
        abi: String = "arm64-v8a",
    ) = UpdateRelease.validated(pkg, version, code, file, bytes, sha, "说明", abi, 26, sdk, listOf("arm64-v8a"))

    @Test fun newerVersionsUseNumericCodesAndImmutableLinks() {
        val target = release()
        assertTrue(target.newerThan(409))
        assertFalse(target.newerThan(410))
        assertFalse(target.newerThan(411))
        assertEquals("https://qingjian.dkv587.de/qingjian-0.4.10-arm64.apk", target.url)
    }

    @Test fun rejectsOtherPackagesAndMalformedMetadata() {
        listOf<() -> UpdateRelease>(
            { release(pkg = "app.qingjian.inputmethod.dev") }, { release(code = 411) },
            { release(version = "0.4.10/../") }, { release(file = "../app.apk") },
            { release(sha = "aa") }, { release(bytes = 0) }, { release(bytes = Long.MAX_VALUE) },
            { release(sdk = 25) }, { release(abi = "x86_64") },
        ).forEach { attempt -> assertThrows(IllegalArgumentException::class.java) { attempt() } }
    }

    @Test fun rejectsUntrustedRedirects() {
        assertTrue(UpdateRelease.trusted(URL(UpdateRelease.INDEX)))
        assertTrue(UpdateRelease.trusted(URL(release().url)))
        for (url in listOf("https://github.com", "https://release-assets.githubusercontent.com/a",
            "http://qingjian.dkv587.de", "https://qingjian.dkv587.de.bad.invalid",
            "https://user@qingjian.dkv587.de", "https://qingjian.dkv587.de:8443/a")) {
            assertFalse(url, UpdateRelease.trusted(URL(url)))
        }
    }

    @Test fun reservesSpaceBeforeDownloading() {
        assertThrows(UpdateFiles.OutOfSpace::class.java) { UpdateFiles.checkSpace(80000000, 80000000) }
        UpdateFiles.checkSpace(100000000, 80000000)
    }
}
