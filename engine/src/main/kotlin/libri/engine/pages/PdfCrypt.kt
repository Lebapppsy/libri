package libri.engine.pages

import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The standard security handler, for a file that opens with no password: most "encrypted" PDFs are, the encryption only
 * carrying what a reader may do with them (a publisher's paper that may be read and printed, not changed). Their streams
 * are unlocked here so the page's words can be read for reflow, as every PDF reader does to show them. Revisions 2 to 4
 * (RC4 and AES-128) and 5 and 6 (AES-256). A file that asks for a password stays shut: [open] gives null.
 * Written from ISO 32000-1, 7.6, and ISO 32000-2, 7.6.4.
 */
internal class PdfCrypt private constructor(
    private val key: ByteArray,
    /** How streams are unlocked: [NONE], [RC4] or one of the two AES. */
    private val streams: Int,
) {
    /** A stream's bytes unlocked; `num` and `gen` are the object the stream is. */
    fun stream(data: ByteArray, num: Int, gen: Int): ByteArray = when (streams) {
        NONE -> data
        RC4 -> rc4(objectKey(num, gen, false), data)
        AES128 -> aes(objectKey(num, gen, true), data)
        else -> aes(key, data)
    }

    /** The file's key with the object's number and generation worked in (algorithm 1); AES-256 uses the file's key itself. */
    private fun objectKey(num: Int, gen: Int, aes: Boolean): ByteArray {
        val md = MessageDigest.getInstance("MD5")
        md.update(key)
        md.update(byteArrayOf(num.toByte(), (num shr 8).toByte(), (num shr 16).toByte(), gen.toByte(), (gen shr 8).toByte()))
        if (aes) md.update(SALT)
        return md.digest().copyOf(minOf(key.size + 5, 16))
    }

    /** AES in CBC mode: the first 16 bytes are the starting block, the last block says how many bytes pad it. */
    private fun aes(k: ByteArray, data: ByteArray): ByteArray {
        if (data.size < 32 || data.size % 16 != 0) {
            // Not whole blocks: the whole blocks there are, or nothing.
            val whole = data.size / 16 * 16
            if (whole < 32) return ByteArray(0)
            return aes(k, data.copyOf(whole))
        }
        return try {
            val c = Cipher.getInstance("AES/CBC/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(k, "AES"), IvParameterSpec(data, 0, 16))
            val out = c.doFinal(data, 16, data.size - 16)
            val pad = out[out.size - 1].toInt() and 0xFF
            if (pad in 1..16 && pad <= out.size) out.copyOf(out.size - pad) else out
        } catch (e: Exception) {
            throw PdfBroken("a stream could not be unlocked")
        }
    }

    companion object {
        const val NONE = 0
        const val RC4 = 1
        const val AES128 = 2
        const val AES256 = 3

        private val PAD = intArrayOf(
            0x28, 0xBF, 0x4E, 0x5E, 0x4E, 0x75, 0x8A, 0x41, 0x64, 0x00, 0x4E, 0x56, 0xFF, 0xFA, 0x01, 0x08,
            0x2E, 0x2E, 0x00, 0xB6, 0xD0, 0x68, 0x3E, 0x80, 0x2F, 0x0C, 0xA9, 0xFE, 0x64, 0x53, 0x69, 0x7A,
        ).let { p -> ByteArray(32) { p[it].toByte() } }
        private val SALT = byteArrayOf(0x73, 0x41, 0x6C, 0x54)

        /** The handler for a file whose /Encrypt dictionary is `e`, opened with no password; null when it does not open so. */
        fun open(f: PdfFile, e: PdfDict, firstId: ByteArray): PdfCrypt? = try {
            opened(f, e, firstId)
        } catch (x: PdfBroken) {
            null
        } catch (x: Exception) {
            null
        }

        private fun opened(f: PdfFile, e: PdfDict, firstId: ByteArray): PdfCrypt? {
            if (f.name(e["Filter"]) != "Standard") return null
            val v = f.number(e["V"])?.toInt() ?: 0
            val r = f.number(e["R"])?.toInt() ?: return null
            val o = (f.resolve(e["O"]) as? PdfString)?.bytes ?: return null
            val u = (f.resolve(e["U"]) as? PdfString)?.bytes ?: return null
            val p = f.number(e["P"])?.toLong()?.toInt() ?: return null
            var bits = f.number(e["Length"])?.toInt() ?: 40
            var method = RC4
            if (v == 4 || v == 5) {
                // The crypt filter streams name, in /CF: its method, and for some its own key length.
                val name = f.name(e["StmF"]) ?: "Identity"
                val filter = f.dict(f.dict(e["CF"])?.get(name))
                method = when (if (name == "Identity") "None" else f.name(filter?.get("CFM")) ?: "None") {
                    "None" -> NONE
                    "V2" -> RC4
                    "AESV2" -> AES128
                    "AESV3" -> AES256
                    else -> return null
                }
                if (v == 4) bits = 128
            }
            if (r >= 5) {
                if (u.size < 48) return null
                val ue = (f.resolve(e["UE"]) as? PdfString)?.bytes ?: return null
                if (ue.size < 32) return null
                val empty = ByteArray(0)
                if (!hash(r, empty, u.copyOfRange(32, 40)).contentEquals(u.copyOf(32))) return null
                val between = hash(r, empty, u.copyOfRange(40, 48))
                val c = Cipher.getInstance("AES/CBC/NoPadding")
                c.init(Cipher.DECRYPT_MODE, SecretKeySpec(between, "AES"), IvParameterSpec(ByteArray(16)))
                return PdfCrypt(c.doFinal(ue, 0, 32), if (method == NONE) NONE else AES256)
            }
            if (r < 2 || r > 4 || bits < 40 || bits > 128 || o.size < 32 || u.size < 32) return null
            val n = if (r == 2) 5 else bits / 8
            // Algorithm 2 with an empty password: the padding itself.
            val md = MessageDigest.getInstance("MD5")
            md.update(PAD)
            md.update(o, 0, 32)
            md.update(byteArrayOf(p.toByte(), (p shr 8).toByte(), (p shr 16).toByte(), (p shr 24).toByte()))
            md.update(firstId)
            if (r >= 4 && f.resolve(e["EncryptMetadata"]) == false) md.update(byteArrayOf(-1, -1, -1, -1))
            var k = md.digest()
            if (r >= 3) repeat(50) { k = MessageDigest.getInstance("MD5").digest(k.copyOf(n)) }
            k = k.copyOf(n)
            // Algorithms 4 and 5: what /U must hold for this key.
            val ok = if (r == 2) rc4(k, PAD).contentEquals(u.copyOf(32)) else {
                val m = MessageDigest.getInstance("MD5")
                m.update(PAD)
                m.update(firstId)
                var x = rc4(k, m.digest())
                for (i in 1..19) x = rc4(ByteArray(k.size) { (k[it].toInt() xor i).toByte() }, x)
                x.contentEquals(u.copyOf(16))
            }
            return if (ok) PdfCrypt(k, method) else null
        }

        /** The hash of revisions 5 (one SHA-256) and 6 (ISO 32000-2's algorithm 2.B) for a password and a salt. */
        private fun hash(r: Int, password: ByteArray, salt: ByteArray): ByteArray {
            var k = MessageDigest.getInstance("SHA-256").digest(password + salt)
            if (r < 6) return k
            var round = 0
            while (true) {
                val one = password + k
                val k1 = ByteArray(one.size * 64)
                for (i in 0 until 64) System.arraycopy(one, 0, k1, i * one.size, one.size)
                val c = Cipher.getInstance("AES/CBC/NoPadding")
                c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(k, 0, 16, "AES"), IvParameterSpec(k, 16, 16))
                val e = c.doFinal(k1)
                var sum = 0
                for (i in 0 until 16) sum += e[i].toInt() and 0xFF
                k = MessageDigest.getInstance(when (sum % 3) { 0 -> "SHA-256"; 1 -> "SHA-384"; else -> "SHA-512" }).digest(e)
                round++
                if (round >= 64 && (e[e.size - 1].toInt() and 0xFF) <= round - 32) break
            }
            return k.copyOf(32)
        }

        /** RC4, the same both ways. */
        fun rc4(key: ByteArray, data: ByteArray): ByteArray {
            val s = IntArray(256) { it }
            var j = 0
            for (i in 0 until 256) {
                j = (j + s[i] + (key[i % key.size].toInt() and 0xFF)) and 0xFF
                val t = s[i]; s[i] = s[j]; s[j] = t
            }
            val out = ByteArray(data.size)
            var a = 0
            var b = 0
            for (n in data.indices) {
                a = (a + 1) and 0xFF
                b = (b + s[a]) and 0xFF
                val t = s[a]; s[a] = s[b]; s[b] = t
                out[n] = (data[n].toInt() xor s[(s[a] + s[b]) and 0xFF]).toByte()
            }
            return out
        }
    }
}
