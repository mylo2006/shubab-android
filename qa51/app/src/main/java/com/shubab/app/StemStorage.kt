package com.shubab.app

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns

internal data class SavedStems(val folder: Uri?, val vocal: Uri, val backing: Uri, val path: String)

internal class StemStorage(private val context: Context) {
    private val resolver get() = context.contentResolver
    private val prefs = context.getSharedPreferences("stem-storage",Context.MODE_PRIVATE)
    var folder: Uri?
        get() = prefs.getString("tree",null)?.let(Uri::parse)
        set(value) { prefs.edit().putString("tree",value?.toString()).apply() }

    fun last(): SavedStems? {
        val vocal = prefs.getString("last_vocal",null) ?: return null
        val backing = prefs.getString("last_backing",null) ?: return null
        return SavedStems(prefs.getString("last_tree",null)?.let(Uri::parse),Uri.parse(vocal),Uri.parse(backing),
            prefs.getString("last_path","") ?: "")
    }

    fun path(tree: Uri?): String = if (tree == null) "Music/SHUBAB" else {
        val id = DocumentsContract.getTreeDocumentId(tree)
        if (tree.authority == "com.android.externalstorage.documents") id
        else "${tree.authority}/$id"
    }

    fun save(tree: Uri?, title: String, vocals: AudioData, backing: AudioData, check: () -> Unit): SavedStems {
        require(tree != null || Build.VERSION.SDK_INT >= 29) { "저장 폴더를 먼저 선택하세요 / Select a storage folder first" }
        val created = mutableListOf<Uri>()
        fun create(name: String): Uri {
            val uri = if (tree != null) {
                val directory = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
                DocumentsContract.createDocument(resolver,directory,"audio/wav",name)
            } else {
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME,name)
                    put(MediaStore.Audio.Media.MIME_TYPE,"audio/wav")
                    put(MediaStore.Audio.Media.RELATIVE_PATH,"Music/SHUBAB/")
                    put(MediaStore.Audio.Media.IS_PENDING,1)
                }
                resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,values)
            }
            return requireNotNull(uri) { "파일 생성 실패 / Cannot create stem file" }.also(created::add)
        }
        fun store(uri: Uri, data: AudioData) {
            requireNotNull(resolver.openOutputStream(uri,"wt")).use { writeStem(it,data,check) }
            val expected = data.frames.toLong()*data.channels*4+56
            val size = resolver.query(uri,arrayOf(OpenableColumns.SIZE),null,null,null)?.use {
                if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
            } ?: -1
            if (size <= 0) requireNotNull(resolver.openInputStream(uri)).use {
                val header = ByteArray(12)
                java.io.DataInputStream(it).readFully(header)
                check(String(header,0,4,Charsets.US_ASCII) == "RIFF" &&
                    String(header,8,4,Charsets.US_ASCII) == "WAVE")
                val bytes = java.nio.ByteBuffer.wrap(header).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(4)
                check(Integer.toUnsignedLong(bytes)+8 in expected..expected+1)
                var total = 12L
                val buffer = ByteArray(64*1024)
                while (true) {
                    check()
                    val read = it.read(buffer)
                    if (read < 0) break
                    total += read
                }
                check(total in expected..expected+1)
            } else check(size in expected..expected+1) { "저장 크기 검증 실패 / Saved stem size mismatch" }
        }
        try {
            val name = title.replace(Regex("[/\\\\:*?\"<>|\\p{Cntrl}]"),"_").take(100).trim().ifBlank { "Audio" }
            val vocal = create("${name}_Vocals.wav")
            val instrumental = create("${name}_Instrumental.wav")
            store(vocal,vocals)
            store(instrumental,backing)
            if (tree == null) for (uri in created) {
                val values = ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING,0) }
                check(resolver.update(uri,values,null,null) > 0) { "파일 게시 실패 / Could not publish stem file" }
            }
            val saved = SavedStems(tree,vocal,instrumental,path(tree))
            prefs.edit().putString("last_tree",tree?.toString()).putString("last_vocal",vocal.toString())
                .putString("last_backing",instrumental.toString()).putString("last_path",saved.path).apply()
            return saved
        } catch (error: Throwable) {
            for (uri in created) runCatching {
                if (tree == null) resolver.delete(uri,null,null) else DocumentsContract.deleteDocument(resolver,uri)
            }
            throw error
        }
    }

    fun share(stems: SavedStems) {
        val uriList = arrayListOf(stems.vocal,stems.backing)
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "audio/wav"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM,uriList)
            clipData = ClipData.newUri(resolver,"SHUBAB stems",stems.vocal).apply { addItem(ClipData.Item(stems.backing)) }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent,"분리 파일 공유 / Share stems"))
    }

    fun openFolder(stems: SavedStems?) {
        val uri = stems?.folder ?: folder ?: DocumentsContract.buildDocumentUri("com.android.externalstorage.documents","primary:Music/SHUBAB")
        val doc = if (DocumentsContract.isTreeUri(uri))
            DocumentsContract.buildDocumentUriUsingTree(uri,DocumentsContract.getTreeDocumentId(uri)) else uri
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(doc,DocumentsContract.Document.MIME_TYPE_DIR)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { context.startActivity(view) }
        catch (_: android.content.ActivityNotFoundException) {
            context.startActivity(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).putExtra(DocumentsContract.EXTRA_INITIAL_URI,doc))
        }
    }
}
