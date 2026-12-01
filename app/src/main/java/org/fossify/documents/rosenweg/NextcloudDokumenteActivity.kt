package org.fossify.documents.rosenweg

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedDispatcher
import androidx.core.content.FileProvider
import ch.rosenweg4303.cloud.AnmeldenActivity
import ch.rosenweg4303.cloud.Eintrag
import ch.rosenweg4303.cloud.KontoSpeicher
import ch.rosenweg4303.cloud.NextcloudZugang
import ch.rosenweg4303.cloud.Rand
import ch.rosenweg4303.cloud.RosenwegAnmeldeSchirm
import ch.rosenweg4303.cloud.RosenwegAnmeldung
import ch.rosenweg4303.cloud.WebDav
import org.fossify.documents.activities.DocumentOpenActivity
import org.fossify.documents.models.DocumentKind
import java.io.File
import java.util.concurrent.Executors

/**
 * Rosenweg (Stefan 26.11.2026): Dokumente aus der Rosenweg-Nextcloud lesen, per WebDAV.
 *
 * Zugang: KontoSpeicher aus commons-rosenweg - auf geteilten Telefonen von Rosenweg Geraet, auf
 * dem eigenen Handy nach dem Anmeldeschirm (Rosenweg-Karte oder Rosenweg-Konto) ueber die Anlage.
 * Zeigt Ordner und die Dateien, die diese App lesen kann (PDF, DOCX, Text, Markdown, CSV, HTML).
 * Antippen laedt die Datei in den Zwischenspeicher und oeffnet sie wie jede andere; Aenderungen
 * gehen nicht zurueck (dafuer: Euro-Office in der Nextcloud).
 */
class NextcloudDokumenteActivity : Activity() {
    companion object {
        private const val APP = "Rosenweg Dokumente (Android)"
        private const val PFAD = "pfad"
        const val BESCHREIBUNG = "Deine Dokumente aus der Rosenweg-Nextcloud lesen: PDF, Word (DOCX), Text, " +
            "Markdown, CSV. Bearbeitet wird in der Nextcloud (Euro-Office)."
    }

    private val netz = Executors.newSingleThreadExecutor()
    private lateinit var titel: TextView
    private lateinit var liste: LinearLayout
    private lateinit var meldung: TextView
    private var pfad = ""
    private var dav: WebDav? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
                if (!hoch()) finish()
            }
        }
        pfad = b?.getString(PFAD) ?: ""
        val rand = dp(16)
        titel = TextView(this).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f); setPadding(rand, rand, rand, dp(8)) }
        meldung = TextView(this).apply { setPadding(rand, dp(8), rand, dp(8)) }
        liste = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val wurzel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(titel)
            addView(meldung)
            addView(ScrollView(context).apply { addView(liste) }, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        // Edge-to-edge (targetSdk 36): Status- und Navigationsleiste freihalten (commons Rand)
        Rand.anwenden(wurzel)
        setContentView(wurzel)
        Rand.leistenSymbole(this)
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString(PFAD, pfad)
    }

    override fun onResume() {
        super.onResume()
        val konto = KontoSpeicher(this).laden()
        dav = konto?.let { WebDav(it, APP) }
        if (konto != null) {
            laden()
        } else if (!RosenwegAnmeldung.geraetDa(this) && RosenwegAnmeldung.angemeldet(this)) {
            // eigenes Handy, in der App angemeldet: Zugang holen statt nochmals anmelden
            titel.text = "Rosenweg-Nextcloud"
            meldung.text = "Verbinde mit der Rosenweg-Nextcloud …"
            liste.removeAllViews()
            NextcloudZugang.nachholenFallsNoetig(this) { fehler ->
                if (isFinishing || isDestroyed) return@nachholenFallsNoetig
                val k = KontoSpeicher(this).laden()
                dav = k?.let { WebDav(it, APP) }
                if (k != null) laden() else nichtAngemeldet(fehler)
            }
        } else {
            nichtAngemeldet()
        }
    }

    override fun onDestroy() {
        netz.shutdownNow()
        super.onDestroy()
    }

    // Ab Android 13 kommt Zurueck (auch die Geste) ueber den OnBackInvokedDispatcher;
    // onBackPressed() bleibt fuer aeltere Versionen.
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!hoch()) super.onBackPressed()
    }

    private fun hoch(): Boolean {
        if (pfad.isEmpty() || dav == null) return false
        pfad = pfad.substringBeforeLast('/', "")
        laden()
        return true
    }

    /** [fehler]: Zugang konnte nicht geholt werden (Text fuer die Person) - dann "Nochmal versuchen". */
    private fun nichtAngemeldet(fehler: String? = null) {
        titel.text = "Rosenweg-Nextcloud"
        meldung.text = if (fehler != null) "Die Verbindung zur Rosenweg-Nextcloud hat nicht geklappt: $fehler"
            else "Nicht angemeldet. Melde dich an (Rosenweg-Karte oder Rosenweg-Konto), " +
                "dann siehst du hier deine Dokumente."
        liste.removeAllViews()
        liste.addView(Button(this).apply {
            text = if (fehler != null) "Nochmal versuchen" else "Anmelden"
            isAllCaps = false
            setOnClickListener {
                val a = this@NextcloudDokumenteActivity
                when {
                    // geteiltes Telefon: Nextcloud-Seite (Zugang kommt von Rosenweg Geraet)
                    RosenwegAnmeldung.geraetDa(a) -> startActivity(Intent(a, AnmeldenActivity::class.java)
                        .putExtra(AnmeldenActivity.EXTRA_BESCHREIBUNG, BESCHREIBUNG))
                    // eigenes Handy: gemeinsamer Anmeldeschirm, der holt den Zugang gleich mit
                    RosenwegAnmeldung.anmeldungNoetig(a) -> startActivity(Intent(a, RosenwegAnmeldeSchirm::class.java)
                        .putExtra(RosenwegAnmeldeSchirm.EXTRA_NEXTCLOUD, true)
                        .putExtra(RosenwegAnmeldeSchirm.EXTRA_ZURUECK_SCHLIESST_APP, false))
                    else -> recreate()
                }
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(16), dp(8), dp(16), 0) })
    }

    private fun laden() {
        val d = dav ?: return
        titel.text = if (pfad.isEmpty()) "Rosenweg-Nextcloud" else pfad.substringAfterLast('/')
        meldung.text = "Lade …"
        liste.removeAllViews()
        val ort = pfad
        netz.execute {
            val ergebnis = try {
                Result.success(d.liste(ort))
            } catch (e: Exception) {
                Result.failure(e)
            }
            runOnUiThread {
                if (isFinishing || ort != pfad) return@runOnUiThread
                ergebnis.onSuccess { zeigen(it) }.onFailure {
                    meldung.text = "Nextcloud nicht erreichbar: ${it.message}"
                }
            }
        }
    }

    private fun lesbar(e: Eintrag) = DocumentKind.fromName(e.name, e.mime) != DocumentKind.OTHER

    private fun zeigen(eintraege: List<Eintrag>) {
        val sichtbar = eintraege.filter { (it.istOrdner || lesbar(it)) && !it.name.startsWith(".") }
            .sortedWith(compareBy<Eintrag>({ !it.istOrdner }, { it.name.lowercase() }))
        meldung.text = if (sichtbar.isEmpty()) "Hier gibt es keine Dokumente." else ""
        meldung.visibility = if (sichtbar.isEmpty()) View.VISIBLE else View.GONE
        for (e in sichtbar) {
            liste.addView(TextView(this).apply {
                text = (if (e.istOrdner) "📁  " else "📄  ") + e.name
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                gravity = Gravity.CENTER_VERTICAL
                minHeight = dp(52)
                setPadding(dp(16), dp(8), dp(16), dp(8))
                setOnClickListener { if (e.istOrdner) { pfad = e.pfad; laden() } else oeffnen(e) }
            })
        }
    }

    /** Herunterladen in den Zwischenspeicher, dann wie jedes Dokument oeffnen (nur lesen). */
    private fun oeffnen(e: Eintrag) {
        val d = dav ?: return
        Toast.makeText(this, "Lade ${e.name} …", Toast.LENGTH_SHORT).show()
        netz.execute {
            try {
                val ordner = File(cacheDir, "nextcloud").apply { mkdirs() }
                // Zwischenspeicher klein halten: was aelter als ein Tag ist, weg
                ordner.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000L }?.forEach { it.delete() }
                val datei = File(ordner, e.name.replace('/', '_'))
                d.herunterladen(e.pfad, datei)
                val uri = FileProvider.getUriForFile(this, "$packageName.rosenweg.dateien", datei)
                runOnUiThread {
                    startActivity(Intent(this, DocumentOpenActivity::class.java)
                        .setDataAndType(uri, e.mime.ifEmpty { "application/octet-stream" })
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                }
            } catch (x: Exception) {
                runOnUiThread { Toast.makeText(this, "Laden fehlgeschlagen: ${x.message}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
