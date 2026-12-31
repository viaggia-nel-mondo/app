// La cifratura è quella di Apple, la stessa che protegge il telefono: qui si chiama soltanto.
@file:OptIn(ExperimentalForeignApi::class)
package ponte

import java.security.GeneralSecurityException
import kotlinx.cinterop.*
import platform.CoreCrypto.*
import platform.posix.size_tVar

/** AES a contatore: lo stesso calcolo cifra e decifra. [first]: il primo blocco del contatore. */
internal fun aesCounter(key: ByteArray, first: ByteArray, b: ByteArray, off: Int, len: Int): ByteArray {
    if (len == 0) return ByteArray(0)
    val out = ByteArray(len)
    memScoped {
        val ref = alloc<CCCryptorRefVar>(); val moved = alloc<size_tVar>()
        val made = CCCryptorCreateWithMode(kCCEncrypt, kCCModeCTR, kCCAlgorithmAES, ccNoPadding, first.refTo(0), key.refTo(0), key.size.convert(), null, 0.convert(), 0, kCCModeOptionCTR_BE, ref.ptr)
        if (made != kCCSuccess) throw GeneralSecurityException("AES $made")
        try {
            val done = b.usePinned { i -> out.usePinned { o -> CCCryptorUpdate(ref.value, i.addressOf(off), len.convert(), o.addressOf(0), len.convert(), moved.ptr) } }
            if (done != kCCSuccess || moved.value.toInt() != len) throw GeneralSecurityException("AES $done")
        } finally { CCCryptorRelease(ref.value) }
    }
    return out
}