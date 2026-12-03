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
 * One dictionary's file set: an .mdx, its optional paired .mdd data
 * volumes, and the loose companion files (.css/.js/.png) living in the
 * same folder.
 * Two backends: direct files (All Files Access) and SAF (system picker).
 */
interface DictFileSet {
    val id: String
    val displayName: String
    val totalSize: Long
    fun openMdx(): ByteSource

    /**
     * ALL .mdd data volumes of this dictionary, in search order:
     * the volume sharing the .mdx's basename first, then numbered
     * siblings <base>.1.mdd, <base>.2.mdd … in numeric order.
     * (Oxford all-in-one keeps its images in the base .mdd and ALL of
     * its audio in the .1 volume — opening only one loses the other.)
     */
    fun openMdds(): List<ByteSource>

    /** Loose companion file by name (case-insensitive); null when absent. */
    fun looseFile(name: String): ByteArray?
}

/**
 * Order [items] (candidate .mdd files) as data volumes for the .mdx
 * whose basename (no extension) is [mdxBase]:
 * same-basename volume first, then <base>.N.mdd by ascending N, then
 * any remaining .mdd files by name. When no same-basename volume
 * exists: all .mdd files sorted by name — unless [familyOnly], where
 * a dictionary not living in its own folder (loose .mdx among others)
 * gets no volumes rather than claiming its neighbours' files.
 */
private fun <T> orderMddVolumes(
    items: List<T>,
    nameOf: (T) -> String,
    mdxBase: String,
    familyOnly: Boolean = false,
): List<T> {
    val mdds = items.filter { nameOf(it).isMdd() }
    val base = mdds.firstOrNull {
        nameOf(it).substringBeforeLast('.').equals(mdxBase, true)
    } ?: return if (familyOnly) emptyList() else mdds.sortedBy { nameOf(it).lowercase() }
    val baseStem = nameOf(base).substringBeforeLast('.')
    val numbered = ArrayList<Pair<Int, T>>()
    val rest = ArrayList<T>()
    for (m in mdds) {
        if (nameOf(m) == nameOf(base)) continue
        val stem = nameOf(m).substringBeforeLast('.')
        val num = stem.takeIf { it.startsWith("$baseStem.", true) }
            ?.substring(baseStem.length + 1)?.toIntOrNull()
        if (num != null) numbered.add(num to m) else rest.add(m)
    }
    return listOf(base) +
        numbered.sortedBy { it.first }.map { it.second } +
        rest.sortedBy { nameOf(it).lowercase() }
}

/** A standalone .mdd (pronunciation library in AudioLib). */
class MddSource(val name: String, val open: () -> ByteSource)

private fun String.isMdx() = endsWith(".mdx", true)
private fun String.isMdd() = endsWith(".mdd", true)

class FileDictFileSet(
    private val mdxFile: File,
    private val mddFiles: List<File>,
    private val folder: File,
    override val displayName: String,
) : DictFileSet {
    override val id: String = "file:" + mdxFile.absolutePath
    override val totalSize: Long =
        folder.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: mdxFile.length()

    override fun openMdx(): ByteSource = FileByteSource(mdxFile)
    override fun openMdds(): List<ByteSource> = mddFiles.map { FileByteSource(it) }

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
                    val mdds = orderMddVolumes(
                        files.filter { it.isFile },
                        { it.name },
                        mdx.nameWithoutExtension,
                    )
                    out.add(FileDictFileSet(mdx, mdds, child, child.name))
                } else if (child.isFile && child.name.isMdx()) {
                    // Loose .mdx in the Dicts root: only its own basename
                    // family (base + numbered siblings), never a
                    // neighbour dictionary's volumes.
                    val mdds = orderMddVolumes(
                        children.filter { it.isFile },
                        { it.name },
                        child.nameWithoutExtension,
                        familyOnly = true,
                    )
                    out.add(
                        FileDictFileSet(
                            child, mdds, dictsDir,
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
    private val mddDocs: List<DocumentFile>,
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
    override fun openMdds(): List<ByteSource> = mddDocs.map { open(it) }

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
            val rootFiles = dictsDir.listFiles()
            for (child in rootFiles.sortedBy { (it.name ?: "").lowercase() }) {
                if (child.isDirectory) {
                    val files = child.listFiles()
                    val mdx = files.filter { it.isFile && (it.name ?: "").isMdx() }
                        .sortedBy { (it.name ?: "").lowercase() }.firstOrNull() ?: continue
                    val mdds = orderMddVolumes(
                        files.filter { it.isFile },
                        { it.name ?: "" },
                        (mdx.name ?: "").substringBeforeLast('.'),
                    )
                    out.add(SafDictFileSet(context, mdx, mdds, child, child.name ?: "词典"))
                } else if (child.isFile && (child.name ?: "").isMdx()) {
                    val mdds = orderMddVolumes(
                        rootFiles.filter { it.isFile },
                        { it.name ?: "" },
                        (child.name ?: "").substringBeforeLast('.'),
                        familyOnly = true,
                    )
                    out.add(SafDictFileSet(context, child, mdds, dictsDir, (child.name ?: "词典").substringBeforeLast('.')))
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
