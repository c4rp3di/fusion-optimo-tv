package com.optimo.navegador

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.UUID

class Mensaje(val id: String, val asunto: String)

/** Buzón desechable. Todas las llamadas bloquean: usar en hilos de fondo. */
class Buzon(val proveedor: String, val direccion: String, private val credencial: String) {
    fun listar(): List<Mensaje> {
        if (proveedor == DUCK) {
            val a = coleccion(pedir("$TM/messages", token = credencial))
            return (0 until a.length()).map { a.getJSONObject(it) }.map { Mensaje(it.getString("id"), it.optString("subject")) }
        }
        val a = JSONObject(pedir("$GM?f=get_email_list&offset=0&sid_token=$credencial")).getJSONArray("list")
        return (0 until a.length()).map { a.getJSONObject(it) }.map { Mensaje(it.getString("mail_id"), it.optString("mail_subject")) }
    }

    /** Asunto y cuerpo como texto plano. */
    fun leer(m: Mensaje): String {
        val cuerpo = if (proveedor == DUCK) {
            val o = JSONObject(pedir("$TM/messages/${m.id}", token = credencial))
            o.optString("text").ifBlank { o.optJSONArray("html")?.join(" ") ?: "" }
        } else {
            JSONObject(pedir("$GM?f=fetch_email&email_id=${m.id}&sid_token=$credencial")).optString("mail_body")
        }
        val limpio = cuerpo.take(200_000).replace(Regex("(?is)<(style|script)[^>]*>.*?</\\1>"), " ")
        return m.asunto + "\n" + android.text.Html.fromHtml(limpio, android.text.Html.FROM_HTML_MODE_LEGACY).toString()
    }

    fun json(): JSONObject = JSONObject().put("p", proveedor).put("d", direccion).put("c", credencial)

    companion object {
        const val DUCK = "DuckMail"
        const val GUERRILLA = "Guerrilla"
        private const val TM = "https://api.duckmail.sbs"
        private const val GM = "https://api.guerrillamail.com/ajax.php"

        fun crear(proveedor: String): Buzon {
            if (proveedor == GUERRILLA) {
                val o = JSONObject(pedir("$GM?f=get_email_address"))
                return Buzon(proveedor, o.getString("email_addr"), URLEncoder.encode(o.getString("sid_token"), "UTF-8"))
            }
            // Solo dominios públicos verificados.
            val lista = coleccion(pedir("$TM/domains"))
            val dominio = (0 until lista.length()).map { lista.getJSONObject(it) }
                .firstOrNull { it.optBoolean("isVerified") && it.isNull("ownerId") }?.getString("domain")
                ?: throw java.io.IOException("DuckMail no ofrece ningún dominio ahora mismo")
            val dir = "u" + UUID.randomUUID().toString().replace("-", "").take(12) + "@" + dominio
            val datos = JSONObject().put("address", dir).put("password", UUID.randomUUID().toString()).toString()
            pedir("$TM/accounts", datos)
            return Buzon(proveedor, dir, JSONObject(pedir("$TM/token", datos)).getString("token"))
        }

        /** Admite la lista como array o como colección Hydra. */
        private fun coleccion(r: String): JSONArray =
            if (r.trim().startsWith("[")) JSONArray(r) else JSONObject(r).getJSONArray("hydra:member")

        private fun pedir(url: String, cuerpo: String? = null, token: String? = null): String {
            val c = ClienteSeguro.abrir(url, java.net.URL(url).host)
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 15000
                c.readTimeout = 20000
                c.setRequestProperty("Accept", "application/json")
                if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
                if (cuerpo != null) {
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/json")
                    c.outputStream.use { it.write(cuerpo.toByteArray()) }
                }
                if (c.responseCode !in 200..299) throw java.io.IOException("error ${c.responseCode}")
                return c.inputStream.bufferedReader().use { it.readText() }
            } finally { c.disconnect() }
        }
    }
}
