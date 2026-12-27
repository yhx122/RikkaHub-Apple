package me.rerere.rikkahub.ui.components.attachments

/** Caller must canonicalize both paths before using this strict child-path check. */
internal fun isStrictDescendantPath(path: String, canonicalRoot: String): Boolean {
    val root = canonicalRoot.trimEnd('/')
    return root.isNotEmpty() && path.length > root.length + 1 && path.startsWith("$root/")
}
