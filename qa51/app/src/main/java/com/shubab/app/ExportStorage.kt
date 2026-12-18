package com.shubab.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract

internal data class SavedExport(val file: Uri, val folder: Uri?, val path: String, val mime: String)

internal class ExportStorage(private val context: Context) {
    private val resolver get() = context.contentResolver
    private val preferences = context.getSharedPreferences("exports", Context.MODE_PRIVATE)
    var selectedFolder: Uri?
        get() = preferences.getString("tree", null)?.let(Uri::parse)
            ?.takeIf { uri -> resolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission } }
        set(tree) { preferences.edit().putString("tree",tree?.toString()).apply() }

    fun remember(saved: SavedExport) {
        if (saved.folder?.let { DocumentsContract.isTreeUri(it) } != true) return
        preferences.edit().putString("file",saved.file.toString()).putString("folder",saved.folder.toString())
            .putString("path",saved.path).putString("mime",saved.mime).apply()
    }

    fun last(): SavedExport? {
        val file = preferences.getString("file",null)?.let(Uri::parse) ?: return null
        val folder = preferences.getString("folder",null)?.let(Uri::parse) ?: return null
        val path = preferences.getString("path",null) ?: return null
        val mime = preferences.getString("mime",null) ?: return null
        return SavedExport(file,folder,path,mime).takeIf {
            resolver.persistedUriPermissions.any { permission ->
                permission.isReadPermission && permission.uri.authority == folder.authority &&
                    runCatching { DocumentsContract.getTreeDocumentId(permission.uri) ==
                        DocumentsContract.getTreeDocumentId(folder) }.getOrDefault(false)
            }
        }
    }
    private val externalStorage = "com.android.externalstorage.documents"

    private fun directory(tree: Uri): Uri =
        DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

    fun create(tree: Uri, mime: String, name: String): Uri =
        requireNotNull(DocumentsContract.createDocument(resolver, directory(tree), mime, name)) {
            "선택한 폴더에 파일을 만들 수 없습니다."
        }

    fun describe(file: Uri, tree: Uri?, mime: String): SavedExport {
        val name = displayName(context, file)
        if (tree != null) return SavedExport(file, directory(tree), "${StemStorage(context).path(tree)}/$name", mime)
        val id = runCatching { DocumentsContract.getDocumentId(file) }.getOrNull()
        val parent = if (file.authority == externalStorage && id != null && ':' in id) {
            val root = id.substringBefore(':')
            val path = id.substringAfter(':').substringBeforeLast('/', "")
            DocumentsContract.buildDocumentUri(externalStorage, "$root:$path")
        } else null
        val path = if (file.authority == externalStorage && id != null) id
        else "${file.authority}/$name"
        return SavedExport(file, parent, path, mime)
    }

    fun share(saved: SavedExport) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = saved.mime
            putExtra(Intent.EXTRA_STREAM, saved.file)
            clipData = ClipData.newUri(resolver, "SHUBAB", saved.file)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "저장한 음원 공유"))
    }

    fun openFolder(saved: SavedExport) {
        val folder = requireNotNull(saved.folder) { "폴더를 열려면 저장 전에 폴더를 지정하세요." }
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW)
                .setDataAndType(folder, DocumentsContract.Document.MIME_TYPE_DIR)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (_: ActivityNotFoundException) {
            context.startActivity(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .putExtra(DocumentsContract.EXTRA_INITIAL_URI, folder))
        }
    }
}
