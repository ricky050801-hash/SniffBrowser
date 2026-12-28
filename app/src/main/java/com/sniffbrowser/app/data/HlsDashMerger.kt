package com.sniffbrowser.app.data

import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File

object HlsDashMerger {
    fun merge(
        videoUrl: String,
        audioUrl: String?,
        outputFile: File,
        headers: Map<String, String>,
    ) {
        check(outputFile.parentFile?.exists() == true || outputFile.parentFile?.mkdirs() == true) {
            "Folder sementara untuk hasil gabungan tidak dapat dibuat."
        }
        outputFile.delete()
        val commonHeaders = headers.toFfmpegHeaders()
        val command = buildList {
            if (audioUrl == null) {
                if (commonHeaders.isNotBlank()) addAll(listOf("-headers", commonHeaders))
                addAll(listOf("-i", videoUrl))
                addAll(listOf("-map", "0:v?", "-map", "0:a?"))
            } else {
                if (commonHeaders.isNotBlank()) addAll(listOf("-headers", commonHeaders))
                addAll(listOf("-i", videoUrl))
                if (commonHeaders.isNotBlank()) addAll(listOf("-headers", commonHeaders))
                addAll(listOf("-i", audioUrl))
                addAll(listOf("-map", "0:v:0", "-map", "1:a:0"))
            }
            addAll(
                listOf(
                    "-c",
                    "copy",
                    "-bsf:a",
                    "aac_adtstoasc",
                    "-movflags",
                    "+faststart",
                    "-y",
                    outputFile.absolutePath,
                ),
            )
        }.joinToString(" ", transform = ::quote)

        val session = FFmpegKit.execute(command)
        if (!ReturnCode.isSuccess(session.returnCode)) {
            outputFile.delete()
            val rawLogs: String = session.allLogsAsString.orEmpty()
            val detail = rawLogs.takeLast(500)
                .ifBlank { "Proses penggabungan FFmpeg gagal tanpa pesan detail." }
            error("Penggabungan stream gagal:\n$detail")
        }
        check(outputFile.isFile && outputFile.length() > 0) {
            "FFmpeg selesai tanpa menghasilkan file MP4."
        }
    }

    private fun Map<String, String>.toFfmpegHeaders(): String =
        entries.joinToString(separator = "\r\n", postfix = "\r\n") { (name, value) ->
            "$name: ${value.replace("\r", "").replace("\n", "")}"
        }

    private fun quote(argument: String): String =
        "'${argument.replace("'", "'\\''")}'"
}
