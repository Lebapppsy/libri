package libri.app.platform

import android.content.Context
import android.content.Intent
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentificationOptions
import com.google.mlkit.nl.languageid.LanguageIdentifier
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions

/**
 * Translation on the phone with ML Kit: the language of some words, a translation between two languages whose files are
 * on the phone, and those files downloaded and deleted. Nothing translated leaves the phone; a language's file comes
 * from Google once, when the reader asks. Every answer arrives on the main thread.
 */
class Translation(private val context: Context) {
    private var identifier: LanguageIdentifier? = null
    /** Translators kept while the book is open, by "from>to". */
    private val translators = mutableMapOf<String, Translator>()
    private val models = RemoteModelManager.getInstance()

    /** The languages ML Kit translates, as BCP 47 codes. */
    fun languages(): List<String> = TranslateLanguage.getAllLanguages()

    /** The most likely language of `text` and how sure it is (0–1); "und" when none. */
    fun detect(text: String, done: (language: String, confidence: Float) -> Unit, failed: (String) -> Unit) {
        val client = identifier ?: LanguageIdentification.getClient(
            LanguageIdentificationOptions.Builder().setConfidenceThreshold(0.1f).build(),
        ).also { identifier = it }
        client.identifyPossibleLanguages(text)
            .addOnSuccessListener { found ->
                val best = found.firstOrNull()
                if (best == null) done("und", 0f) else done(best.languageTag, best.confidence)
            }
            .addOnFailureListener { failed(it.message ?: "The language could not be told") }
    }

    /** The languages whose files are on the phone (English always is). */
    fun downloaded(done: (List<String>) -> Unit, failed: (String) -> Unit) {
        models.getDownloadedModels(TranslateRemoteModel::class.java)
            .addOnSuccessListener { list -> done(list.map { it.language }) }
            .addOnFailureListener { failed(it.message ?: "The language files could not be listed") }
    }

    /** Downloads a language's file (any network). */
    fun download(language: String, done: () -> Unit, failed: (String) -> Unit) {
        models.download(TranslateRemoteModel.Builder(language).build(), DownloadConditions.Builder().build())
            .addOnSuccessListener { done() }
            .addOnFailureListener { failed(it.message ?: "The download failed") }
    }

    /** Deletes a language's file; its translators go with it. */
    fun remove(language: String, done: () -> Unit, failed: (String) -> Unit) {
        for (key in translators.keys.filter { it.startsWith("$language>") || it.endsWith(">$language") }) translators.remove(key)?.close()
        models.deleteDownloadedModel(TranslateRemoteModel.Builder(language).build())
            .addOnSuccessListener { done() }
            .addOnFailureListener { failed(it.message ?: "The file could not be deleted") }
    }

    /** Translates `text` from one language to another; both files must be on the phone. */
    fun translate(text: String, from: String, to: String, done: (String) -> Unit, failed: (String) -> Unit) {
        val translator = translators.getOrPut("$from>$to") {
            com.google.mlkit.nl.translate.Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build())
        }
        translator.translate(text)
            .addOnSuccessListener { done(it) }
            .addOnFailureListener { failed(it.message ?: "The translation failed") }
    }

    /** Whether the phone has an app that translates words given to it. */
    fun hasTranslatorApp(): Boolean = Intent(Intent.ACTION_TRANSLATE).resolveActivity(context.packageManager) != null

    /** Hands `text` to the phone's translator app: false when there is none. */
    fun openTranslatorApp(text: String): Boolean {
        if (!hasTranslatorApp()) return false
        return try {
            context.startActivity(Intent(Intent.ACTION_TRANSLATE).putExtra(Intent.EXTRA_TEXT, text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Lets go of the translators and the language identifier (the book closed). */
    fun close() {
        for (translator in translators.values) translator.close()
        translators.clear()
        identifier?.close()
        identifier = null
    }
}
