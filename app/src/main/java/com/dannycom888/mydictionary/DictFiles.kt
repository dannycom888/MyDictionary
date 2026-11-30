package com.dannycom888.mydictionary

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.dannycom888.mydictionary.mdict.ByteSource
import com.dannycom888.mydictionary.mdict.ChannelByteSource
import com.dannycom888.mydictionary.mdict.FileByteSource
import java.io.File
import java.io.FileInputStream

/**
 * One dictionary's file set: an .mdx, its optional paired .mdd, and the
 * loose companion files (.css/.js/.png) living in the same folder.
 * Two backends: direct files (All Files Access) and SAF (system picker).
 */
interface DictFileSet {
    val id: String
    val displayName: String
    val totalSize: Long
    fun openMdx(): ByteSource
    fun openMdd(): ByteSource?

    /** Loose companion file by name (case-insensitive); null when absent. */
    fun looseFile(name: String): ByteArray?
}

/** A standalone .mdd (pronunciation library in AudioLib). */
class MddSource(val name: String, val open: () -> ByteSource)

private fun String.isMdx() = endsWith(".mdx", true)
private fun String.isMdd() = endsWith(".mdd", true)

class FileDictFileSet(
    private val mdxFile: File,
    private val mddFile: File?,
    private val folder: File,
    override val displayName: String,
) : DictFileSet {
    override val id: String = "file:" + mdxFile.absolutePath
    override val totalSize: Long =
        folder.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: mdxFile.length()

    override fun openMdx(): ByteSource = FileByteSource(mdxFile)
    override fun openMdd(): ByteSource? = mddFile?.let { FileByteSource(it) }

    override fun looseFile(name: String): ByteArray? {
        val base = name.replace('\\', '/').substringAfterLast('/')
        val f = folder.listFiles()?.firstOrNull {
            it.isFile && it.name.equals(base, true)
        } ?: return null
        return try { f.readBytes() } catch (e: Exception) { null }
    }

    companion object {
        /** Scan a Dicts directory: subfolders = one dictionary each; loose .mdx files too. */
        fun scan(dictsDir: File): List<FileDictFileSet> {
            if (!dictsDir.isDirectory) return emptyList()
            val out = ArrayList<FileDictFileSet>()
            val children = dictsDir.listFiles()?.sortedBy { it.name.lowercase() } ?: return out
            for (child in children) {
                if (child.isDirectory) {
                    val files = child.listFiles() ?: continue
                    val mdx = files.filter { it.isFile && it.name.isMdx() }
                        .sortedBy { it.name.lowercase() }.firstOrNull() ?: continue
                    val mdd = files.filter { it.isFile && it.name.isMdd() }
                        .firstOrNull { it.nameWithoutExtension.equals(mdx.nameWithoutExtension, true) }
                        ?: files.filter { it.isFile && it.name.isMdd() }
                            .sortedBy { it.name.lowercase() }.firstOrNull()
                    out.add(FileDictFileSet(mdx, mdd, child, child.name))
                } else if (child.isFile && child.name.isMdx()) {
                    val mdd = children.firstOrNull {
                        it.isFile && it.name.isMdd() &&
                            it.nameWithoutExtension.equals(child.nameWithoutExtension, true)
                    }
                    out.add(
                        FileDictFileSet(
                            child, mdd, dictsDir,
                            child.nameWithoutExtension,
                        )
                    )
                }
            }
            return out
        }
    }
}

class SafDictFileSet(
    private val context: Context,
    private val mdxDoc: DocumentFile,
    private val mddDoc: DocumentFile?,
    private val folderDoc: DocumentFile,
    override val displayName: String,
) : DictFileSet {
    override val id: String = "saf:" + mdxDoc.uri.toString()
    override val totalSize: Long =
        folderDoc.listFiles().filter { it.isFile }.sumOf { it.length() }

    private fun open(doc: DocumentFile): ByteSource {
        val pfd = context.contentResolver.openFileDescriptor(doc.uri, "r")
            ?: throw IllegalStateException("无法打开 ${doc.name}")
        val channel = FileInputStream(pfd.fileDescriptor).channel
        return ChannelByteSource(channel)
    }

    override fun openMdx(): ByteSource = open(mdxDoc)
    override fun openMdd(): ByteSource? = mddDoc?.let { open(it) }

    override fun looseFile(name: String): ByteArray? {
        val base = name.replace('\\', '/').substringAfterLast('/')
        val doc = folderDoc.listFiles().firstOrNull {
            it.isFile && (it.name ?: "").equals(base, true)
        } ?: return null
        return try {
            context.contentResolver.openInputStream(doc.uri)?.use { it.readBytes() }
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        /** Scan a SAF tree: the picked root's Dicts/ child, or the picked dir itself. */
        fun scanRoot(context: Context, root: DocumentFile): Pair<List<SafDictFileSet>, List<MddSource>> {
            val dictsDir = root.listFiles().firstOrNull {
                it.isDirectory && (it.name ?: "").equals("Dicts", true)
            } ?: root
            val out = ArrayList<SafDictFileSet>()
            for (child in dictsDir.listFiles().sortedBy { (it.name ?: "").lowercase() }) {
                if (child.isDirectory) {
                    val files = child.listFiles()
                    val mdx = files.filter { it.isFile && (it.name ?: "").isMdx() }
                        .sortedBy { (it.name ?: "").lowercase() }.firstOrNull() ?: continue
                    val mdd = files.filter { it.isFile && (it.name ?: "").isMdd() }
                        .sortedBy { (it.name ?: "").lowercase() }.firstOrNull()
                    out.add(SafDictFileSet(context, mdx, mdd, child, child.name ?: "词典"))
                } else if (child.isFile && (child.name ?: "").isMdx()) {
                    out.add(SafDictFileSet(context, child, null, dictsDir, (child.name ?: "词典").substringBeforeLast('.')))
                }
            }
            val audioDir = root.listFiles().firstOrNull {
                it.isDirectory && (it.name ?: "").equals("AudioLib", true)
            }
            val audio = ArrayList<MddSource>()
            if (audioDir != null) {
                for (f in audioDir.listFiles()) {
                    if (f.isFile && (f.name ?: "").isMdd()) {
                        audio.add(MddSource(f.name ?: "发音库") {
                            val pfd = context.contentResolver.openFileDescriptor(f.uri, "r")
                                ?: throw IllegalStateException("无法打开发音库")
                            ChannelByteSource(FileInputStream(pfd.fileDescriptor).channel)
                        })
                    }
                }
            }
            return out to audio
        }
    }
}

/** Placeholder so SAF imports in non-SAF files don't warn. */
@Suppress("unused")
private val unusedUri: Uri? = null
