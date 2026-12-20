package app.torsher.androidtv

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URLDecoder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class NativeCatalogTest {
    @Test fun sessionAndCache() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        val requests = java.util.concurrent.CopyOnWriteArrayList<String>()
        server.createContext("/media/api/") { exchange ->
            val route=exchange.requestURI
            requests.add(URLDecoder.decode(route.toString(),"UTF-8"))
            val result = when(route.path.removePrefix("/media/api/")) {
                "profiles" -> """{"selected":true,"currentId":"test","items":[{"id":"test","language":"ru_RU"}]}"""
                "home" -> """{"rows":[{"name":"Today","items":[]}]}"""
                "catalog/search" -> """{"items":[{"id":"tmdb:movie:1"}]}"""
                "catalog/titles/tmdb:movie:1" -> """{"title":"Test"}"""
                "catalog/titles/tmdb:movie:1/extras" -> """{"similar":[]}"""
                else -> """{"profileId":"someone-else"}"""
            }.toByteArray()
            exchange.sendResponseHeaders(if(exchange.requestHeaders.getFirst("Cookie")=="viewer=test")200 else 401,result.size.toLong())
            exchange.responseBody.use { it.write(result) }
        }
        server.start()
        try {
            val api=NativeCatalog("http://127.0.0.1:"+server.address.port+"/media") { "viewer=test" }
            for(mode in listOf("all","series","movies","all","series")) assertEquals(1,api.home(mode).getJSONArray("rows").length())
            assertEquals(3,requests.count { it.startsWith("/media/api/home?") })
            assertTrue(requests.any { it.contains("language=ru-RU") && it.contains("expectedProfileId=test") })
            val id=api.search("Клан Сопрано").single().getString("id")
            assertTrue(requests.last().contains("query=Клан Сопрано"))
            assertEquals("Test",api.title(id).getString("title"))
            assertTrue(api.titleExtras(id).has("similar"))
            val e = runCatching { api.get("/api/mine",mapOf("expectedProfileId" to "test")) }.exceptionOrNull()
            assertEquals(409,(e as NativeCatalog.Failure).status)
            api.clear()
            api.home("all")
            assertEquals(4,requests.count { it.startsWith("/media/api/home?") })
        } finally { server.stop(0) }
    }
}
