package kr.smartdialer.data.store

import kr.smartdialer.core.ports.FavoriteCallAction
import kr.smartdialer.core.ports.FavoriteNumber
import org.json.JSONArray
import org.json.JSONObject

object FavoriteJson {
    fun decode(json: String): List<FavoriteNumber> {
        val rows = JSONArray(json)
        return (0 until rows.length()).map { index -> rows.getJSONObject(index).let {
            FavoriteNumber(if (it.isNull("contactLookupKey")) null else it.getString("contactLookupKey"),
                it.getString("displayName"), it.getString("number"),
                FavoriteCallAction.entries.firstOrNull { action -> action.name == it.optString("callAction") } ?: FavoriteCallAction.DIAL)
        } }
    }

    fun encode(rows: List<FavoriteNumber>): String = JSONArray().apply {
        rows.forEach { value -> put(JSONObject()
            .put("contactLookupKey", value.contactLookupKey ?: JSONObject.NULL)
            .put("displayName", value.displayName).put("number", value.normalizedNumber)
            .put("callAction", value.callAction.name)) }
    }.toString()
}
