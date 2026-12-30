// SPDX-License-Identifier: GPL-3.0-or-later
package code.name.monkey.retromusic.fragments.search

import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.AtomicFile
import android.view.ViewGroup
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.fragments.LibraryViewModel
import code.name.monkey.retromusic.personal.LibraryDiff
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.*
import org.koin.androidx.viewmodel.ext.android.activityViewModel
import java.io.File
import java.io.InputStream

class CompareDialog : DialogFragment() {
    private val library: LibraryViewModel by activityViewModel()
    private val saved by lazy { AtomicFile(File(requireContext().noBackupFilesDir, "vk-reference.tsv")) }
    private var job: Job? = null
    private var panel: LinearLayout? = null
    private var document: Uri? = null
    private val prefs by lazy { requireContext().getSharedPreferences("comparison_document", 0) }
    private var pending: LibraryDiff.ListData? = null
    private var child: Dialog? = null
    private val open = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            fromDocument(uri)
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context = requireContext()
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (resources.displayMetrics.density * 22).toInt()
            setPadding(pad, pad / 2, pad, pad / 2)
        }
        panel = box
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.vk_title)
            .setView(ScrollView(context).apply { addView(box) })
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        reset(R.string.vk_wait)
        library.getSongs().observe(this) { if (panel != null) compare { pending } }
        return dialog
    }

    private fun reset(id: Int) {
        panel?.removeAllViews()
        note(getString(id))
    }

    private fun note(message: String) {
        panel?.addView(TextView(requireContext()).apply {
            text = message
            textSize = 15f
            setPadding(0, 12, 0, 12)
        })
    }

    private fun action(label: String, run: () -> Unit) {
        panel?.addView(com.google.android.material.button.MaterialButton(
            requireContext(), null, com.google.android.material.R.attr.materialButtonOutlinedStyle
        ).apply {
            text = label
            isAllCaps = false
            setOnClickListener { run() }
        }, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun fromDocument(uri: Uri) {
        val resolver = requireContext().contentResolver
        document = uri
        compare { resolver.openInputStream(uri)!!.use { read(it) } }
    }

    private fun remember(uri: Uri?) {
        val resolver = requireContext().contentResolver
        val old = prefs.getString("uri", null)?.let(Uri::parse)
        val flag = Intent.FLAG_GRANT_READ_URI_PERMISSION
        val next = uri?.takeIf {
            try { resolver.takePersistableUriPermission(it, flag); true }
            catch (_: SecurityException) { false }
        }
        prefs.edit().putString("uri", next?.toString()).apply()
        if (old != null && old != next) {
            try { resolver.releasePersistableUriPermission(old, flag) }
            catch (_: SecurityException) { /* grant already expired */ }
        }
    }

    private fun inputs() {
        action(getString(R.string.vk_file)) {
            try { open.launch(arrayOf("*/*")) }
            catch (_: ActivityNotFoundException) { toast(R.string.vk_bad) }
        }
        action(getString(R.string.vk_paste)) {
            val input = EditText(requireContext()).apply {
                maxLines = 7
                minLines = 3
                hint = "Artist — Title"
                filters = arrayOf(android.text.InputFilter.LengthFilter(LibraryDiff.LIMIT + 1))
            }
            child = MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.vk_paste)
                .setView(input).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.vk_compare) { _, _ ->
                    val text = input.text.toString()
                    document = null
                    compare { LibraryDiff.parse(text) }
                }.show()
        }
    }

    private fun read(stream: InputStream): LibraryDiff.ListData {
        val bytes = ByteArray(LibraryDiff.LIMIT + 1)
        var count = 0
        while (count < bytes.size) {
            val n = stream.read(bytes, count, bytes.size - count)
            if (n < 0) break
            require(n > 0)
            count += n
        }
        require(count <= LibraryDiff.LIMIT)
        return LibraryDiff.parse(String(bytes, 0, count, Charsets.UTF_8))
    }

    private fun compare(source: () -> LibraryDiff.ListData?) {
        val songs = library.getSongs().value ?: return
        job?.cancel()
        reset(R.string.vk_busy)
        val file = saved
        job = lifecycleScope.launch {
            try {
                val previous = withContext(Dispatchers.IO) {
                    try { file.openRead().use { read(it) } }
                    catch (_: java.io.FileNotFoundException) { null }
                }
                pending = withContext(Dispatchers.IO) { source() }
                val list = pending ?: previous
                if (list == null) reset(R.string.vk_guide)
                else {
                    val report = withContext(Dispatchers.Default) {
                        val local = songs.asSequence().map {
                            ensureActive()
                            LibraryDiff.Row(it.artistName, it.title)
                        }
                        LibraryDiff.compare(list.rows, local.asIterable(), previous?.rows)
                    }
                    panel?.removeAllViews()
                    if (pending == null) {
                        note(getString(R.string.vk_known))
                        prefs.getString("uri", null)?.let { uri ->
                            action(getString(R.string.vk_refresh)) { fromDocument(Uri.parse(uri)) }
                        }
                    }
                    note(getString(R.string.vk_count, list.rows.size, report.found, list.skipped))
                    group(R.string.vk_added, report.added)
                    group(R.string.vk_missing, report.missing)
                    group(R.string.vk_review, report.review, report.candidates)
                    if (report.found == list.rows.size) note(getString(R.string.vk_empty))
                    if (pending != null && list.skipped == 0) {
                        if (document != null) note(getString(R.string.vk_access))
                        action(getString(R.string.vk_save)) { save(list) }
                    } else if (list.skipped > 0) note(getString(R.string.vk_incomplete))
                }
                inputs()
                if (previous != null) action(getString(R.string.vk_forget)) {
                    child = MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.vk_forget)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            lifecycleScope.launch {
                                withContext(Dispatchers.IO) { file.delete() }
                                remember(null)
                                compare { null }
                            }
                        }.show()
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                reset(R.string.vk_bad)
                inputs()
                if (pending != null || document != null) action(getString(android.R.string.cancel)) {
                    document = null
                    compare { null }
                }
            }
        }
    }

    private fun save(list: LibraryDiff.ListData) {
        val file = saved
        reset(R.string.vk_busy)
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val bytes = list.rows.joinToString("\n") { it.artist + "\t" + it.title }.toByteArray()
                    require(bytes.size <= LibraryDiff.LIMIT)
                    val stream = file.startWrite()
                    try { stream.write(bytes); file.finishWrite(stream) }
                    catch (e: Exception) { file.failWrite(stream); throw e }
                }
                remember(document)
                toast(R.string.vk_saved)
                compare { null }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { reset(R.string.vk_bad); inputs() }
        }
    }

    private fun group(title: Int, rows: List<LibraryDiff.Row>, local: Map<String, Set<String>> = emptyMap()) {
        if (rows.isEmpty()) return
        action(getString(title) + " · " + rows.size) {
            val labels = rows.map { row ->
                val artists = local[row.song]
                if (artists.isNullOrEmpty()) row.toString()
                else getString(R.string.vk_pair, row.toString(), artists.joinToString(" · ", limit = 5))
            }
            val adapter = ArrayAdapter(requireContext(), android.R.layout.simple_list_item_1, labels)
            child = MaterialAlertDialogBuilder(requireContext()).setTitle(title)
                .setAdapter(adapter) { _, i -> sources(rows[i]) }
                .setNegativeButton(android.R.string.cancel, null).show()
        }
    }

    private fun sources(row: LibraryDiff.Row) {
        val query = Uri.encode(row.artist + " " + row.title)
        fun visit(url: String) {
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url + query))) }
            catch (_: ActivityNotFoundException) { toast(R.string.vk_open_error) }
        }
        val options = arrayOf(getString(R.string.vk_check_offer), "SoundCloud", "Bandcamp")
        child = MaterialAlertDialogBuilder(requireContext()).setTitle(row.toString())
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        val intent = Intent().setClassName("io.github.muzzikon.tagcleaner",
                            "io.github.muzzikon.tagcleaner.SourceSearch")
                            .putExtra("artist", row.artist).putExtra("title", row.title)
                        try { startActivity(intent) }
                        catch (_: ActivityNotFoundException) { toast(R.string.vk_need_cleaner) }
                    }
                    1 -> visit("https://soundcloud.com/search/sounds?q=")
                    else -> visit("https://bandcamp.com/search?q=")
                }
            }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun toast(id: Int) = Toast.makeText(requireContext(), id, Toast.LENGTH_SHORT).show()

    override fun onDestroyView() {
        child?.dismiss()
        child = null
        panel = null
        job?.cancel()
        super.onDestroyView()
    }
}
