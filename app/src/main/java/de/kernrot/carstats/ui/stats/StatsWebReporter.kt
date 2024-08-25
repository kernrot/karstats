package de.kernrot.carstats.ui.stats

import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URI
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection
import kotlin.time.TimeSource

class StatsWebReporter {
    companion object {

        fun sendStats(url: String, statsJson: String) : String {

            val timeSource = TimeSource.Monotonic
            val start = timeSource.markNow()


            // build connection + post request
            val destUrl = URL(url)
            val conn = destUrl.openConnection() as HttpsURLConnection
            conn.useCaches = false
            conn.requestMethod = "POST"
            conn.doInput = true // enable sending a body

            //set content headers
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            conn.setRequestProperty("Content-Length", statsJson.length.toString())

            // Send post request
            val wr = DataOutputStream(conn.outputStream)

            //sending the body
            wr.writeBytes(statsJson)
            wr.flush()
            wr.close()

            val finish = timeSource.markNow()
            val dur = (finish-start).inWholeMilliseconds

            return "($dur ms) " + conn.responseCode.toString() + conn.responseMessage
        }
    }
}