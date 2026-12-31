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
    private var bookmark: String? = null
    private var webImport = false
    private val prefs by lazy { requireContext().getSharedPreferences("comparison_document", 0) }
    private var pending: LibraryDiff.ListData? = null
    private var child: Dialog? = null
    private var audio: Uri? = null
    private var selectedOffer: MusicCatalog.Offer? = null
    private var transfer: Job? = null
    private val downloadFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val offer = selectedOffer
        selectedOffer = null
        if (tree != null && offer != null) {
            prefs.edit().putString("downloadStart",tree.toString()).apply()
            val app = requireContext().applicationContext
            val (box,bar,label) = loading(offer.title)
            transfer = lifecycleScope.launch {
                try {
                    MusicCatalog.download(app,offer,tree) { value ->
                        bar.isIndeterminate = value > 100
                        bar.progress = value.coerceAtMost(100)
                        label.text = if (value > 100) getString(R.string.catalog_check) else "$value %"
                    }
                    box.dismiss()
                    toast(R.string.vk_imported)
                    library.onMediaStoreChanged()
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    box.dismiss()
                    toast(R.string.catalog_error)
                }
            }
        }
    }

    private fun loading(title: String): Triple<Dialog,ProgressBar,TextView> {
        val ctx = requireContext()
        val bar = ProgressBar(ctx,null,android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true }
        val label = TextView(ctx)
        val content = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (24 * resources.displayMetrics.density).toInt()
            setPadding(pad,pad/2,pad,pad/2)
            addView(label)
            addView(bar)
        }
        val box = MaterialAlertDialogBuilder(ctx).setTitle(title).setView(content)
            .setNegativeButton(android.R.string.cancel) { _,_ -> transfer?.cancel() }
            .setOnCancelListener { transfer?.cancel() }.show()
        child = box
        return Triple(box,bar,label)
    }

    private fun catalog(text: String) {
        val ctx = requireContext()
        val (box,_,label) = loading(text)
        label.text = "Audius · Openverse"
        transfer = lifecycleScope.launch {
            val results = MusicCatalog.search(text)
            box.dismiss()
            val problem = if (results.failed.isEmpty()) "" else
                getString(R.string.catalog_failed,results.failed.joinToString())
            val dialog = MaterialAlertDialogBuilder(ctx).setNegativeButton(android.R.string.cancel,null)
            if (results.items.isEmpty()) {
                dialog.setTitle(text).setMessage(listOf(
                    if (results.failed.size < 2) getString(R.string.catalog_empty) else "",problem
                ).filter { it.isNotEmpty() }.joinToString("\n"))
            } else {
                dialog.setTitle(getString(R.string.catalog_choose) + if (problem.isEmpty()) "" else "\n$problem")
                dialog.setItems(results.items.map { it.label() }.toTypedArray()) { _,i ->
                    val item = results.items[i]
                    child = MaterialAlertDialogBuilder(ctx).setTitle(R.string.catalog_confirm)
                        .setMessage(item.label() + "\n\n" + getString(R.string.catalog_target))
                        .setNegativeButton(android.R.string.cancel,null)
                        .setPositiveButton(R.string.catalog_folder) { _,_ ->
                            selectedOffer = item
                            downloadFolder.launch(prefs.getString("downloadStart",null)?.let(Uri::parse))
                        }.show()
                }
            }
            child = dialog.show()
        }
    }

    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    private fun youtube(query: String) {
        val ctx = requireContext()
        val view = android.webkit.WebView(ctx)
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mediaPlaybackRequiresUserGesture = true
            mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        view.setDownloadListener { _,_,_,_,_ -> }
        view.webViewClient = object : android.webkit.WebViewClient() {
            override fun shouldOverrideUrlLoading(v: android.webkit.WebView, r: android.webkit.WebResourceRequest): Boolean {
                val u = r.url
                return u.scheme != "https" || u.host !in setOf("music.youtube.com","consent.youtube.com","www.youtube.com")
            }
        }
        val box = android.app.Dialog(ctx)
        box.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val layout = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(Button(ctx).apply { text = getString(R.string.catalog_back); setOnClickListener { box.dismiss() } })
            addView(view,LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1f))
        }
        box.setContentView(layout)
        box.setOnDismissListener { view.stopLoading(); layout.removeView(view); view.destroy() }
        box.setOnKeyListener { _,key,event ->
            if (key == android.view.KeyEvent.KEYCODE_BACK && view.canGoBack()) {
                if (event.action == android.view.KeyEvent.ACTION_UP) view.goBack()
                true
            } else false
        }
        child = box
        box.show()
        box.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT)
        view.loadUrl("https://music.youtube.com/search?q=" + query)
    }
    private val destination = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder ->
        val input = audio
        audio = null
        if (folder != null && input != null) {
            val app = requireContext().applicationContext
            lifecycleScope.launch {
                reset(R.string.vk_copying)
                try {
                    withContext(Dispatchers.IO) {
                        code.name.monkey.retromusic.personal.ImportTrack.copy(app,input,folder)
                    }
                    toast(R.string.vk_imported)
                    library.onMediaStoreChanged()
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { toast(R.string.vk_import_error) }
                compare { pending }
            }
        }
    }
    private val pickAudio = registerForActivityResult(ActivityResultContracts.OpenDocument()) { input ->
        if (input != null) {
            audio = input
            toast(R.string.vk_pick_folder)
            destination.launch(null)
        }
    }
    private val open = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importDocument(uri)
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

    private data class Page(val track: LibraryDiff.Row, val url: Uri, val note: String)
    private val pageFile by lazy { AtomicFile(File(requireContext().noBackupFilesDir,"artist-pages.tsv")) }
    private var pages = emptyList<Page>()

    private fun parsePages(text: String): List<Page> {
        require(text.length <= 256*1024 && '\uFFFD' !in text)
        val lines = text.removePrefix("\uFEFF").lineSequence().iterator()
        require(lines.next() == "RETRO-PAGES-1")
        val parsed = lines.asSequence().filter { it.isNotBlank() }.map { line ->
            val f = line.split('\t')
            require(f.size == 4 && f.all { it.length in 1..300 && it.none(Char::isISOControl) })
            val u = Uri.parse(f[2])
            require(u.scheme == "https" && u.encodedAuthority == u.host &&
                u.host in setOf("ncs.io","laylo.com","hypeddit.com","www.toneden.io") &&
                u.encodedPath.orEmpty().matches(Regex("/[a-zA-Z0-9_-]+(?:/[a-zA-Z0-9_-]+)*/?")) &&
                u.query == null && u.fragment == null)
            val track = LibraryDiff.Row(f[0],f[1])
            require(track.credit.isNotBlank() && track.song.isNotBlank())
            Page(track,u,f[3])
        }.toList()
        require(parsed.size in 1..500 && parsed.distinctBy { it.track.key }.size == parsed.size)
        return parsed
    }

    private fun showPage(item: Page) {
        child = MaterialAlertDialogBuilder(requireContext()).setTitle(item.track.toString())
            .setMessage(item.note + "\n\n" + item.url)
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.pages_go) { _,_ ->
                val extras = Bundle().apply {
                    putBinder("android.support.customtabs.extra.SESSION",null)
                    putInt("android.support.customtabs.extra.TITLE_VISIBILITY",1)
                }
                try { startActivity(Intent(Intent.ACTION_VIEW,item.url).putExtras(extras)) }
                catch (_: ActivityNotFoundException) { toast(R.string.vk_open_error) }
            }.show()
    }

    private fun showPages() {
        val items = pages
        val adapter = object : ArrayAdapter<Page>(requireContext(), android.R.layout.simple_list_item_2, items) {
            override fun getView(position: Int, convertView: android.view.View?, parent: ViewGroup): android.view.View {
                val item = items[position]
                val pad = (parent.resources.displayMetrics.density * 12).toInt()
                val row = convertView as? LinearLayout ?: LinearLayout(parent.context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(2*pad,pad,2*pad,pad)
                    addView(TextView(context).apply {
                        textSize = 16f
                        setTypeface(typeface,android.graphics.Typeface.BOLD)
                    })
                    addView(TextView(context).apply {
                        setPadding(0,pad/3,0,0)
                        textSize = 14f
                        alpha = 0.82f
                    })
                }
                (row.getChildAt(0) as TextView).text = item.track.title
                (row.getChildAt(1) as TextView).text = item.track.artist + "\n" + item.url.host + " · " + item.note
                return row
            }
        }
        child = MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.pages_title)
            .setAdapter(adapter) { _,i ->
                showPage(items[i])
            }.setNegativeButton(android.R.string.cancel,null)
            .setNeutralButton(R.string.vk_forget) { _,_ ->
                child = MaterialAlertDialogBuilder(requireContext()).setMessage(R.string.pages_remove)
                    .setNegativeButton(android.R.string.cancel,null)
                    .setPositiveButton(android.R.string.ok) { _,_ ->
                        pageFile.delete()
                        compare { pending }
                    }.show()
            }.show()
    }

    private fun importDocument(uri: Uri) {
        val resolver = requireContext().contentResolver
        lifecycleScope.launch {
            try {
                val content = withContext(Dispatchers.IO) {
                    requireNotNull(resolver.openInputStream(uri)).use { readTextLimited(it) }
                }
                if (content.removePrefix("\uFEFF").lineSequence().firstOrNull() != "RETRO-PAGES-1") {
                    webImport = false
                    document = uri
                    compare { LibraryDiff.parse(content) }
                    return@launch
                }
                val count = withContext(Dispatchers.Default) { parsePages(content).size }
                child = MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.pages_title)
                    .setMessage(getString(R.string.pages_add,count))
                    .setNegativeButton(android.R.string.cancel,null)
                    .setPositiveButton(android.R.string.ok) { _,_ ->
                        val target = pageFile
                        lifecycleScope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    val out = target.startWrite()
                                    try { out.write(content.toByteArray()); target.finishWrite(out) }
                                    catch (e: Exception) { target.failWrite(out); throw e }
                                }
                                compare { pending }
                            } catch(e: CancellationException) { throw e }
                            catch(_: Exception) { toast(R.string.vk_bad) }
                        }
                    }.show()
            } catch(e: CancellationException) { throw e }
            catch(_: Exception) { toast(R.string.vk_bad) }
        }
    }

    private fun fromDocument(uri: Uri) {
        val resolver = requireContext().contentResolver
        webImport = false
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
        action(getString(R.string.vk_online)) {
            try {
                child = VkPlaylist.show(requireContext(),prefs.getString("playlist", null)) { text, address ->
                    document = null
                    bookmark = address
                    webImport = true
                    compare { LibraryDiff.parse(text) }
                }
            } catch (_: Exception) { toast(R.string.vk_open_error) }
        }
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
                    webImport = false
                    val text = input.text.toString()
                    document = null
                    compare { LibraryDiff.parse(text) }
                }.show()
        }
    }

    private fun read(stream: InputStream) = LibraryDiff.parse(readTextLimited(stream))

    private fun readTextLimited(stream: InputStream): String {
        val bytes = ByteArray(LibraryDiff.LIMIT + 1)
        var count = 0
        while (count < bytes.size) {
            val n = stream.read(bytes, count, bytes.size - count)
            if (n < 0) break
            require(n > 0)
            count += n
        }
        require(count <= LibraryDiff.LIMIT)
        return String(bytes, 0, count, Charsets.UTF_8)
    }

    private fun compare(source: () -> LibraryDiff.ListData?) {
        val songs = library.getSongs().value ?: return
        job?.cancel()
        reset(R.string.vk_busy)
        val file = saved
        val reference = pageFile
        job = lifecycleScope.launch {
            try {
                pages = withContext(Dispatchers.IO) {
                    try { reference.openRead().use { parsePages(readTextLimited(it)) } }
                    catch (_: java.io.IOException) { emptyList() }
                    catch (_: IllegalArgumentException) { emptyList() }
                }
                val previous = withContext(Dispatchers.IO) {
                    try { file.openRead().use { read(it) } }
                    catch (_: java.io.FileNotFoundException) { null }
                }
                pending = withContext(Dispatchers.IO) { source() }
                val list = pending ?: previous
                if (list == null) reset(R.string.vk_guide)
                else {
                    val (report,queue) = withContext(Dispatchers.Default) {
                        val local = songs.map {
                            ensureActive()
                            LibraryDiff.Row(it.artistName, it.title)
                        }
                        val byKey = HashMap<String,Int>()
                        local.forEachIndexed { i, row -> byKey.putIfAbsent(row.key,i) }
                        LibraryDiff.compare(list.rows, local, previous?.rows) to
                            list.rows.mapNotNull { row -> byKey[row.key]?.let { songs[it] } }
                    }
                    panel?.removeAllViews()
                    if (pending == null) {
                        note(getString(R.string.vk_known))
                        val stamp = prefs.getLong("stamp",0)
                        if (stamp > 0) note(java.text.DateFormat.getDateTimeInstance(
                            java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(stamp)))
                        prefs.getString("uri", null)?.let { uri ->
                            action(getString(R.string.vk_refresh)) { fromDocument(Uri.parse(uri)) }
                        }
                    }
                    note(getString(R.string.vk_count, list.rows.size, report.found, list.skipped))
                    group(R.string.vk_list_rows,list.rows)
                    if (queue.isNotEmpty()) action(getString(R.string.vk_play,queue.size)) {
                        code.name.monkey.retromusic.helper.MusicPlayerRemote.openQueue(queue,0,true)
                        dismiss()
                    }
                    group(R.string.vk_added, report.added)
                    group(R.string.vk_missing, report.missing)
                    group(R.string.vk_review, report.review, report.candidates)
                    if (report.found == list.rows.size) note(getString(R.string.vk_empty))
                    if (pending != null && list.skipped == 0) {
                        if (document != null) note(getString(R.string.vk_access))
                        val omitted = withContext(Dispatchers.Default) {
                            val keys = list.rows.mapTo(hashSetOf()) { it.key }
                            previous?.rows?.count { it.key !in keys } ?: 0
                        }
                        if (omitted > 0 && previous != null) {
                            note(getString(R.string.vk_omitted,omitted))
                            action(getString(R.string.vk_merge)) { save(list,previous) }
                            action(getString(R.string.vk_replace)) {
                                child = MaterialAlertDialogBuilder(requireContext())
                                    .setMessage(getString(R.string.vk_omitted,omitted))
                                    .setPositiveButton(R.string.vk_replace) { _,_ -> save(list) }
                                    .setNegativeButton(android.R.string.cancel,null).show()
                            }
                        } else action(getString(R.string.vk_save)) { save(list) }
                        action(getString(android.R.string.cancel)) { document = null; compare { null } }
                    } else if (list.skipped > 0) note(getString(R.string.vk_incomplete))
                }
                if (pages.isNotEmpty()) action(getString(R.string.pages_title) + " · " + pages.size) { showPages() }
                inputs()
                if (list != null || pages.isNotEmpty()) action(getString(R.string.vk_import)) {
                    pickAudio.launch(arrayOf("audio/*"))
                }
                if (list != null) action(getString(R.string.vk_rescan)) {
                    code.name.monkey.retromusic.personal.LibraryDialog.open(parentFragmentManager,true)
                }
                if (previous != null) action(getString(R.string.vk_forget)) {
                    child = MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.vk_forget)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            lifecycleScope.launch {
                                withContext(Dispatchers.IO) { file.delete() }
                                prefs.edit().remove("playlist").remove("stamp").apply()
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

    private fun save(list: LibraryDiff.ListData, previous: LibraryDiff.ListData? = null) {
        val file = saved
        reset(R.string.vk_busy)
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val updated = if (previous == null) list else LibraryDiff.merge(list,previous)
                    val bytes = updated.rows.joinToString("\n") { it.artist + "\t" + it.title }.toByteArray()
                    require(bytes.size <= LibraryDiff.LIMIT)
                    val stream = file.startWrite()
                    try { stream.write(bytes); file.finishWrite(stream) }
                    catch (e: Exception) { file.failWrite(stream); throw e }
                }
                prefs.edit().putLong("stamp", System.currentTimeMillis())
                    .putString("playlist", if (webImport) bookmark else null).apply()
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
            child = MaterialAlertDialogBuilder(requireContext()).setTitle(getString(title) + " · " + rows.size)
                .setAdapter(adapter) { _, i -> sources(rows[i]) }
                .setNegativeButton(android.R.string.cancel, null).show()
        }
    }

    private fun sources(row: LibraryDiff.Row) {
        val text = row.artist + " " + row.title
        val query = Uri.encode(text)
        val search = "https://www.google.com/search?q="
        fun web(terms: String) {
            val url = search + Uri.encode(text + " " + terms)
            try { startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url))) }
            catch (_: ActivityNotFoundException) { toast(R.string.vk_open_error) }
        }
        fun visit(url: String) {
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url + query))) }
            catch (_: ActivityNotFoundException) { toast(R.string.vk_open_error) }
        }
        val linked = pages.firstOrNull { it.track.key == row.key }
        val options = listOfNotNull(linked?.let { getString(R.string.pages_go) + " · " + it.url.host },
            getString(R.string.catalog_search),"YouTube Music",getString(R.string.vk_x_library), getString(R.string.vk_import),
            getString(R.string.vk_free), getString(R.string.vk_gates),
            getString(R.string.vk_bandcamp), getString(R.string.vk_check_offer),
            "SoundCloud", "Bandcamp", getString(R.string.vk_copy)).toTypedArray()
        child = MaterialAlertDialogBuilder(requireContext()).setTitle(row.toString())
            .setItems(options) { _, which ->
                when (which - (if (linked == null) 2 else 3)) {
                    -3 -> linked?.let(::showPage)
                    -2 -> catalog(text)
                    -1 -> youtube(query)
                    0 -> {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://vk.ru/audio"))
                            .setPackage("ua.itaysonlab.vkx")
                        try { startActivity(intent) }
                        catch (_: ActivityNotFoundException) { toast(R.string.vk_x_missing) }
                    }
                    1 -> pickAudio.launch(arrayOf("audio/*"))
                    2 -> web("\"free download\" (artist OR label OR official)")
                    3 -> web("(site:hypeddit.com OR site:toneden.io OR site:fanlink.tv OR site:ffm.to) \"free download\"")
                    4 -> web("site:bandcamp.com (\"name your price\" OR \"free download\")")
                    5 -> {
                        val intent = Intent().setClassName("io.github.muzzikon.tagcleaner",
                            "io.github.muzzikon.tagcleaner.SourceSearch")
                            .putExtra("artist", row.artist).putExtra("title", row.title)
                        try { startActivity(intent) }
                        catch (_: ActivityNotFoundException) { toast(R.string.vk_need_cleaner) }
                    }
                    6 -> visit("https://soundcloud.com/search/sounds?q=")
                    7 -> visit("https://bandcamp.com/search?q=")
                    else -> {
                        val clipboard = requireContext().getSystemService(android.content.ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("Track",row.toString()))
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun toast(id: Int) = Toast.makeText(requireContext(), id, Toast.LENGTH_SHORT).show()

    override fun onDestroyView() {
        transfer?.cancel()
        child?.dismiss()
        child = null
        panel = null
        job?.cancel()
        super.onDestroyView()
    }
}
