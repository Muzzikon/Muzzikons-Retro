// SPDX-License-Identifier: GPL-3.0-or-later
package code.name.monkey.retromusic.personal

import android.app.Dialog
import android.os.Bundle
import android.os.Environment
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.lifecycleScope
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.fragments.LibraryViewModel
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.*
import org.koin.androidx.viewmodel.ext.android.activityViewModel
import java.io.File

class LibraryDialog : DialogFragment() {
    private val library: LibraryViewModel by activityViewModel()
    private var job: Job? = null
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@registerForActivityResult
        val path = runCatching {
            require(uri.authority == "com.android.externalstorage.documents")
            val (volume, child) = DocumentsContract.getTreeDocumentId(uri).split(":", limit = 2)
            val root = if (volume == "primary") Environment.getExternalStorageDirectory()
                else File("/storage",volume).also { require(volume.matches(Regex("[a-zA-Z0-9-]+"))) }
            File(root,child).canonicalFile.also {
                require(it.path.startsWith(root.canonicalPath + "/") && it.isDirectory && it.canRead())
            }
        }.getOrNull()
        if (path == null) Toast.makeText(requireContext(),R.string.local_folder,Toast.LENGTH_LONG).show()
        else edit(path.path, false)
    }

    private fun edit(path: String, existing: Boolean) {
        val actions = listOf(R.string.recursive_folder, R.string.direct_only, R.string.exclude_folder,
            R.string.remove_rule).take(if (existing) 4 else 3).map { getString(it) }.toMutableList()
        MaterialAlertDialogBuilder(requireContext()).setTitle(path)
            .setItems(actions.toTypedArray()) { _, index ->
                val updated = Folders.rules(requireContext()).filter { it.drop(1) != path }.toMutableList()
                if (index < 3) updated.add("+=-"[index] + path)
                Folders.save(requireContext(), updated)
                library.onMediaStoreChanged()
                val manager = parentFragmentManager
                dismissNow()
                open(manager, false)
            }.show()
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val rules = Folders.rules(requireContext())
        val builder = MaterialAlertDialogBuilder(requireContext())
        val content = layoutInflater.inflate(R.layout.personal_library, null)
        val summary = content.findViewById<android.widget.TextView>(R.id.folder_summary)
        val refreshing = requireArguments().getBoolean("refresh")
        builder.setTitle(if (refreshing) R.string.refresh_personal else R.string.personal_folders)
            .setView(content)
            .setNegativeButton(if (refreshing) android.R.string.cancel else R.string.personal_done,null)
        if (refreshing) {
            summary.setText(R.string.refreshing_library)
            content.findViewById<android.view.View>(R.id.folder_actions).visibility = android.view.View.GONE
            content.findViewById<android.view.View>(R.id.folder_progress).visibility = android.view.View.VISIBLE
        } else {
            summary.setText(if (rules.isEmpty()) R.string.folder_hint else R.string.folder_edit_hint)
            val list = content.findViewById<android.widget.LinearLayout>(R.id.folder_list)
            val prefs = requireContext().getSharedPreferences("personal_library",0)
            list.addView(com.google.android.material.materialswitch.MaterialSwitch(list.context).apply {
                setText(R.string.vk_top_guests)
                isChecked = prefs.getBoolean("topGuests",false)
                setOnCheckedChangeListener { _,checked ->
                    prefs.edit().putBoolean("topGuests",checked).apply()
                    library.onMediaStoreChanged()
                }
            })
            for (rule in rules) {
                val label = when(rule.first()) {
                    '+' -> R.string.recursive_folder
                    '=' -> R.string.direct_only
                    else -> R.string.exclude_folder
                }
                val path = rule.drop(1)
                val entry = com.google.android.material.button.MaterialButton(
                    list.context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
                entry.isAllCaps = false
                entry.gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
                entry.text = getString(label) + "\n" + path
                entry.setOnClickListener { edit(path,true) }
                list.addView(entry,-1,-2)
            }
            val add = content.findViewById<com.google.android.material.button.MaterialButton>(R.id.folder_add)
            add.backgroundTintList?.defaultColor?.let { color ->
                val light = androidx.core.graphics.ColorUtils.calculateLuminance(color) > 0.179
                add.setTextColor(if (light) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
            }
            add.setOnClickListener { picker.launch(null) }
            content.findViewById<android.view.View>(R.id.folder_scan).setOnClickListener {
                MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.full_scan_personal)
                    .setMessage(R.string.full_scan_warning)
                    .setNegativeButton(android.R.string.cancel,null)
                    .setPositiveButton(R.string.personal_start) { _,_ ->
                        val manager = parentFragmentManager
                        dismissNow()
                        open(manager, true, true)
                    }.show()
            }
        }
        return builder.create()
    }

    override fun onStart() {
        super.onStart()
        val dialog = requireDialog() as AlertDialog
        if (requireArguments().getBoolean("refresh") && job == null) {
            val progress = dialog.findViewById<com.google.android.material.progressindicator.LinearProgressIndicator>(R.id.folder_progress)!!
            val summary = dialog.findViewById<android.widget.TextView>(R.id.folder_summary)!!
            val app = requireContext().applicationContext
            job = lifecycleScope.launch {
                try {
                    val full = requireArguments().getBoolean("full")
                    val result = withContext(Dispatchers.IO) {
                        Folders.refresh(app, full) { done, total ->
                            launch(Dispatchers.Main) {
                                val percent = (100L * done / total).toInt()
                                progress.setProgressCompat(percent,true)
                                summary.text = "$percent%   ·   $done / $total"
                            }
                        }
                    }
                    library.onMediaStoreChanged()
                    Toast.makeText(app,getString(R.string.scan_result,result[0],result[1],result[2]),Toast.LENGTH_LONG).show()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.e("PersonalLibrary","Refresh failed",e)
                    Toast.makeText(app,R.string.refresh_failure,Toast.LENGTH_LONG).show()
                }
                dismissAllowingStateLoss()
            }
        }
    }

    override fun onDestroyView() {
        job?.cancel()
        job = null
        super.onDestroyView()
    }

    companion object {
        fun open(manager: FragmentManager, refresh: Boolean, full: Boolean = false) {
            if (manager.findFragmentByTag("personal") != null) return
            LibraryDialog().apply {
                arguments = Bundle().apply {
                    putBoolean("refresh",refresh)
                    putBoolean("full",full)
                }
            }.show(manager,"personal")
        }
    }
}
