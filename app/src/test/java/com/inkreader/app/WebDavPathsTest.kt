package com.inkreader.app

import com.inkreader.app.data.webdav.WebDavPaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebDavPathsTest {

    @Test
    fun absolutePathUnderBase() {
        assertEquals("book.epub", WebDavPaths.relative("/dav/abc/book.epub", "/dav/abc"))
    }

    @Test
    fun selfWithTrailingSlash() {
        assertEquals("", WebDavPaths.relative("/dav/abc/", "/dav/abc"))
    }

    @Test
    fun selfWithoutTrailingSlash() {
        assertEquals("", WebDavPaths.relative("/dav/abc", "/dav/abc"))
    }

    @Test
    fun nestedDirectory() {
        assertEquals("sub/x.epub", WebDavPaths.relative("/dav/abc/sub/x.epub", "/dav/abc"))
        assertEquals("sub", WebDavPaths.relative("/dav/abc/sub/", "/dav/abc"))
    }

    @Test
    fun fullUrlHref() {
        assertEquals(
            "sub/x.epub",
            WebDavPaths.relative("https://dav.xxx.com/dav/abc/sub/x.epub", "/dav/abc")
        )
    }

    @Test
    fun rootBase() {
        assertEquals("x.epub", WebDavPaths.relative("/x.epub", ""))
        assertEquals("x.epub", WebDavPaths.relative("https://dav.xxx.com/x.epub", ""))
    }

    @Test
    fun encodedChineseName() {
        assertEquals(
            "中文 书.epub",
            WebDavPaths.relative("/dav/abc/%E4%B8%AD%E6%96%87%20%E4%B9%A6.epub", "/dav/abc")
        )
    }

    @Test
    fun blankHrefReturnsNull() {
        assertNull(WebDavPaths.relative("", "/dav/abc"))
        assertNull(WebDavPaths.relative("   ", "/dav/abc"))
    }
}
