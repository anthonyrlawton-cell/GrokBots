package com.oracle.wear.disposablegateway

import java.io.File

/**
 * CLI for emulator tests. Prints pins to a temp file outside the repo.
 * Never writes secrets into the git tree.
 */
fun main(args: Array<String>) {
    val httpsPort = args.getOrNull(0)?.toIntOrNull() ?: 18443
    val cleartextPort = args.getOrNull(1)?.toIntOrNull() ?: 18080
    val outFile = args.getOrNull(2)?.let { File(it) }
        ?: File(System.getProperty("java.io.tmpdir"), "oracle-disposable-gateway-pins.txt")
    val gateway = DisposableGateway(httpsPort = httpsPort, cleartextPort = cleartextPort)
    gateway.start()
    outFile.writeText(
        buildString {
            appendLine("baseUrl=${gateway.baseUrl}")
            appendLine("leafPin=${gateway.cert.leafPin}")
            appendLine("spkiPin=${gateway.cert.spkiPin}")
            appendLine("authHeaderName=Authorization")
            appendLine("authHeaderValue=Bearer ${gateway.token}")
            appendLine("cleartextPort=${gateway.boundCleartextPort}")
        }
    )
    println("disposable gateway listening on ${gateway.baseUrl}")
    println("pins written to ${outFile.absolutePath}")
    Runtime.getRuntime().addShutdownHook(Thread {
        gateway.close()
        outFile.delete()
    })
    Thread.currentThread().join()
}
