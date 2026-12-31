// SPDX-License-Identifier: GPL-3.0-or-later
package code.name.monkey.retromusic.fragments.search

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.*
import android.widget.LinearLayout
import android.widget.TextView
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.personal.LibraryDiff
import org.json.JSONArray

/** No JS interface, cookies, form fields or network responses are read by the app. */
internal object VkPlaylist {
    private val pages = setOf("vk.com","www.vk.com","m.vk.com","vk.ru","www.vk.ru","m.vk.ru")
    private val hosts = pages + setOf("id.vk.com","id.vk.ru","login.vk.com","login.vk.ru","oauth.vk.com","oauth.vk.ru")
    private fun allowed(uri: Uri) = uri.scheme == "https" && uri.host in hosts &&
        uri.userInfo == null && uri.port in listOf(-1,443) && uri.encodedAuthority == uri.host
    private fun playlist(uri: Uri) = allowed(uri) && uri.host in pages &&
        Regex("""^/(?:audio(?:s-?\d+)?|music|audio_playlist-?\d+_\d+|music/playlist/-?\d+_\d+)/?$""")
            .matches(uri.path.orEmpty())

    private const val READ = """
    (() => {
      const clean = s => (s||'').replace(/\s+/g,' ').trim();
      const get = (n,s) => clean(n.querySelector(s)?.innerText);
      const rows=[];
      for(const n of document.querySelectorAll('.audio_row,.AudioRow,.audio_item,.audioItem,[data-testid="audio_row"],[data-testid="music_track"],[class*="AudioRow__root"],[class*="AudioTrack__root"],[class*="AudioCell__root"],[data-testid="audio_track"],[data-testid="music_track_row"]')){
        if(!n.getClientRects().length || n.closest('aside,header,footer,[aria-hidden="true"]'))continue;
        const artist=get(n,'.audio_row__performers,.AudioRow__artists,.audio_item__artist,.ai_artist,[data-testid="audio_artist"],[class*="AudioRow__artists"],[class*="AudioTrack__artist"],[class*="AudioCell__artist"],[class*="AudioRow__performer"],.audio_artist,.audio_performer,.vkuiSimpleCell__subtitle');
        let title=get(n,'.audio_row__title_inner,.AudioRow__title,.audio_item__title,.ai_title,[data-testid="audio_title"],[class*="AudioRow__title"],[class*="AudioTrack__title"],[class*="AudioCell__title"],.audio_title,.vkuiSimpleCell__children')||get(n,'.audio_row__title');
        const version=get(n,'.audio_row__title_extra,.audio_row__subtitle,.ai_subtitle');
        if(version && !title.includes(version))title+=' '+version;
        if(artist && title && !/^(Подробнее|More|Details)/i.test(artist) && artist.length+title.length<=1023)rows.push([artist,title]);
        if(rows.length>=20000)break;
      }
      if(!rows.length){
        // Mobile VK also renders virtualized lists without stable CSS class names.
        const duration = /^(?:\d{1,2}:)?\d{1,3}:\d{2}$/;
        const excluded = 'nav,header,footer,aside,form,[aria-hidden="true"],[contenteditable="true"]';
        const walker = document.createTreeWalker(document.body,NodeFilter.SHOW_TEXT);
        let node;
        while((node=walker.nextNode()) && rows.length<20000){
          if(!duration.test(clean(node.nodeValue)))continue;
          let el=node.parentElement;
          if(!el || el.closest(excluded)||!el.getClientRects().length)continue;
          for(let level=0;el && level<7;level++,el=el.parentElement){
            if(el===document.body||el.childElementCount>24)break;
            const lines=el.innerText.split(/\n+/).map(clean).filter(Boolean);
            if(lines.filter(t=>duration.test(t)).length>1 || lines.length>7)break;
            const auxiliary=/^(?:Подробнее|ещё|меню|more|details|show more|more options)(?:\s*[»›…]+)?$/i;
            const values=lines.filter(t=>!auxiliary.test(t)&&!duration.test(t) && !/^(E|Explicit|16\+|18\+|⋯|…)$/.test(t));
            if(values.length<2)continue;
            const byline=get(el,'[class*="artist" i],[class*="performer" i],[class*="subtitle" i]');
            const artist=byline&&values.includes(byline)&&byline!==values[0]?byline:values[1];
            const title=values[0];
            if(title&&artist&&title.length+artist.length<=1023)rows.push([artist,title]);
            break;
          }
        }
      }
      return rows;
    })()
    """

    @SuppressLint("SetJavaScriptEnabled")
    fun show(context: Context, address: String?, done: (String,String?) -> Unit): android.app.Dialog {
        val web = WebView(context).apply { setBackgroundColor(android.graphics.Color.WHITE) }
        val panel = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val status = TextView(context).apply {
            val pad = (16*resources.displayMetrics.density).toInt()
            setPadding(pad,pad/2,pad,pad/2)
            setText(R.string.vk_browser_help)
        }
        panel.addView(status)
        panel.addView(web, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1f))
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            mediaPlaybackRequiresUserGesture = true
        }
        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        web.setDownloadListener { _,_,_,_,_ -> }
        val tracks = linkedSetOf<String>()
        var size = 0
        var page: String? = null
        var closed = false
        var collecting = false
        var generation = 0
        var blocked = false
        val dialog = android.app.Dialog(context)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val bar = LinearLayout(context)
        fun control(id: Int) = com.google.android.material.button.MaterialButton(
            context,null,com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            setText(id)
            isAllCaps = false
            setPadding(0,0,0,0)
            textSize = 12f
            minWidth = 0
            bar.addView(this,LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f))
        }
        val menu = control(R.string.vk_menu)
        val collectButton = control(R.string.vk_collect)
        control(android.R.string.cancel).setOnClickListener { dialog.dismiss() }
        val acceptButton = control(R.string.vk_compare)
        panel.addView(bar,1)
        dialog.setContentView(panel,ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT))
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        fun reset() {
            generation++
            tracks.clear()
            size = 0
            page = null
            collecting = false
            blocked = false
            acceptButton.isEnabled = false
            collectButton.setText(R.string.vk_collect)
            status.setText(R.string.vk_browser_help)
        }
        val poll = object : Runnable {
            override fun run() {
                if (closed || !collecting || blocked) return
                if (page != web.url) { reset(); return }
                val epoch = generation
                web.evaluateJavascript(READ) { result ->
                    if (closed || !collecting || epoch != generation || page != web.url) return@evaluateJavascript
                    try {
                        val rows = JSONArray(result)
                        for (i in 0 until rows.length()) {
                            val pair = rows.getJSONArray(i)
                            val line = pair.getString(0) + "\t" + pair.getString(1)
                            if (line.length > 1024 || line in tracks) continue
                            size += line.toByteArray().size + 1
                            if (size > LibraryDiff.LIMIT || tracks.size >= 20000) {
                                blocked = true
                                status.setText(R.string.vk_bad)
                                acceptButton.isEnabled = false
                                return@evaluateJavascript
                            }
                            tracks.add(line)
                        }
                        status.text = context.getString(R.string.vk_collect_count,tracks.size)
                        acceptButton.isEnabled = tracks.isNotEmpty()
                    } catch (_: Exception) { status.setText(R.string.vk_bad) }
                    web.postDelayed(this,1000)
                }
            }
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                request.isForMainFrame && !allowed(request.url)
            override fun onPageFinished(view: WebView,url: String) {
                if (!closed && allowed(Uri.parse(url))) cookies.flush()
            }
            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                reset()
                if (!allowed(Uri.parse(url))) view.stopLoading()
                else status.text = Uri.parse(url).host + " · " + context.getString(R.string.vk_browser_help)
            }
        }
        dialog.setOnDismissListener {
            closed = true
            cookies.flush()
            web.removeCallbacks(poll)
            web.stopLoading()
            panel.removeView(web)
            web.destroy()
        }
        dialog.show()
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT)
        acceptButton.isEnabled = false
        menu.setOnClickListener {
            com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setItems(arrayOf(context.getString(R.string.vk_login),
                    context.getString(R.string.vk_my_music),context.getString(R.string.vk_link),
                    context.getString(R.string.vk_back),context.getString(R.string.vk_desktop),context.getString(R.string.vk_logout))) { _, choice ->
                    when (choice) {
                        0 -> web.loadUrl("https://m.vk.ru/")
                        1 -> web.loadUrl("https://m.vk.ru/audio")
                        2 -> {
                            val field = android.widget.EditText(context).apply {
                                hint = "https://vk.ru/music/playlist/…"
                                maxLines = 3
                                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
                            }
                            com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                                .setTitle(R.string.vk_link).setView(field)
                                .setNegativeButton(android.R.string.cancel,null)
                                .setPositiveButton(android.R.string.ok) { _,_ ->
                                    val uri = Uri.parse(field.text.toString().trim())
                                    if (allowed(uri) && uri.host in pages &&
                                        (uri.path.orEmpty().startsWith("/music") || uri.path.orEmpty().startsWith("/audio")))
                                        web.loadUrl(uri.toString())
                                    else status.setText(R.string.vk_bad_link)
                                }.show()
                        }
                        3 -> if (web.canGoBack()) web.goBack()
                        5 -> {
                            com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                                .setMessage(R.string.vk_logout_check)
                                .setNegativeButton(android.R.string.cancel,null)
                                .setPositiveButton(R.string.vk_logout) { _,_ ->
                                    reset()
                                    web.stopLoading()
                                    cookies.removeAllCookies {
                                        cookies.flush()
                                        WebStorage.getInstance().deleteAllData()
                                        if (!closed) dialog.dismiss()
                                    }
                                }.show()
                        }
                        4 -> {
                            web.settings.userAgentString = web.settings.userAgentString.replace("Mobile","").replace("Android","Linux")
                            web.settings.useWideViewPort = true
                            web.settings.loadWithOverviewMode = true
                            web.loadUrl("https://vk.ru/audios")
                        }
                    }
                }.show()
        }
        collectButton.setOnClickListener {
            if (collecting) { reset(); return@setOnClickListener }
            val uri = Uri.parse(web.url.orEmpty())
            if (!allowed(uri) || uri.host !in pages || !uri.path.orEmpty().startsWith("/audio") &&
                !uri.path.orEmpty().startsWith("/music")) {
                status.setText(R.string.vk_browser_help)
                return@setOnClickListener
            }
            page = web.url
            collecting = true
            collectButton.setText(R.string.vk_reset)
            poll.run()
        }
        acceptButton.setOnClickListener {
            if (blocked || tracks.isEmpty() || page != web.url) return@setOnClickListener
            val uri = Uri.parse(page!!)
            val bookmark = if (playlist(uri)) uri.buildUpon().clearQuery().fragment(null).build().toString() else null
            val data = tracks.toList()
            val send: (List<String>) -> Unit = { selection ->
                cookies.flush()
                dialog.dismiss()
                done(selection.joinToString("\n"),bookmark)
            }
            if (data.size == 1) send(data)
            else com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle(R.string.vk_range)
                .setItems(arrayOf(context.getString(R.string.vk_all,data.size),
                    context.getString(R.string.vk_choose),context.getString(R.string.vk_first_two),
                    context.getString(R.string.vk_first_ten))) { _, index ->
                    if (index != 1) {
                        send(when(index) { 2 -> data.take(2); 3 -> data.take(10); else -> data })
                    } else {
                        val checked = BooleanArray(data.size)
                        val labels = data.map { it.replace("\t"," — ") }.toTypedArray()
                        var count = 0
                        val picker = com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                            .setTitle(R.string.vk_choose)
                            .setMultiChoiceItems(labels,checked) { box, position, selected ->
                                checked[position] = selected
                                count += if (selected) 1 else -1
                                val button = (box as androidx.appcompat.app.AlertDialog)
                                    .getButton(android.content.DialogInterface.BUTTON_POSITIVE)
                                button.isEnabled = count > 0
                                button.text = context.getString(R.string.vk_compare) + " · " + count
                            }
                            .setNegativeButton(android.R.string.cancel,null)
                            .setPositiveButton(R.string.vk_compare) { _,_ ->
                                send(data.filterIndexed { i,_ -> checked[i] })
                            }.show()
                        picker.getButton(android.content.DialogInterface.BUTTON_POSITIVE).isEnabled = false
                    }
                }.show()
        }
        web.loadUrl(address?.takeIf { playlist(Uri.parse(it)) } ?: "https://m.vk.com/audio")
        return dialog
    }
}
