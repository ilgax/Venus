package dev.ilgax.venus.client.ui.page

import dev.ilgax.venus.client.ui.component.HoverSet
import dev.ilgax.venus.client.ui.component.SegmentThumb
import dev.ilgax.venus.client.ui.component.VenusControls
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.render.VenusIcons
import dev.ilgax.venus.client.ui.widget.VenusList
import dev.ilgax.venus.client.ui.widget.VenusTextField
import dev.ilgax.venus.client.ui.widget.scrollbarForList
import dev.ilgax.venus.protocol.FileRootPacket
import dev.ilgax.venus.protocol.MAX_FILE_ROOT_LABEL_LENGTH
import dev.ilgax.venus.state.SessionState
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget

/**
 * The Files page's root setup: lists the server's file roots and adds, edits or removes them.
 * The server checks every change and writes it to its config.
 */
internal class FileRootsSetup(
    private val saveRoot: (action: String, id: String?, label: String, path: String, writable: Boolean) -> String,
    private val requestRoots: () -> String,
    private val confirm: (String, String, () -> Unit, ModalKind) -> Unit,
    private val toast: (ToastKind, String, String) -> Unit,
    private val onClose: () -> Unit,
) {
    private val nameField = VenusTextField(UiRuntime.font(), width = 120, placeholder = "Name, e.g. Configs")
    private val pathField = VenusTextField(UiRuntime.font(), width = 200, placeholder = "Folder, e.g. config (empty = server)")
    private var bounds = Bounds(0, 0, 0, 0)
    private var list: VenusList? = null
    private var editingId: String? = null
    private var writable = false
    private var pendingRequest: String? = null
    private var pendingWasAdd = false
    private var prefilled = false
    private var handledRequest: String? = null
    private var buttonBounds: Map<String, Bounds> = emptyMap()
    private var modeBounds: List<Bounds> = emptyList()
    private val hovers = HoverSet()
    private val modeThumb = SegmentThumb()

    init {
        nameField.editBox.setMaxLength(MAX_FILE_ROOT_LABEL_LENGTH)
        pathField.editBox.setMaxLength(1024)
    }

    fun widgets(): List<AbstractWidget> = listOf(nameField.editBox, pathField.editBox)

    fun setVisible(visible: Boolean) {
        nameField.setVisible(visible)
        pathField.setVisible(visible)
    }

    fun layout(pageBounds: Bounds) {
        bounds = pageBounds
        val formLabelY = bounds.bottom - 24 - VenusSpacing.SM - VenusDimensions.INPUT_HEIGHT - 12
        list = VenusList(Bounds(bounds.x, bounds.y + 20, bounds.width, (formLabelY - VenusSpacing.SM - bounds.y - 20).coerceAtLeast(40)))
        val fieldY = formLabelY + 11
        val nameWidth = (bounds.width * 0.3f).toInt()
        val modeWidth = VenusControls.segmentedWidth(UiRuntime.font(), MODES)
        nameField.layout(Bounds(bounds.x, fieldY, nameWidth, VenusDimensions.INPUT_HEIGHT))
        pathField.layout(
            Bounds(bounds.x + nameWidth + 6, fieldY, bounds.width - nameWidth - modeWidth - 12, VenusDimensions.INPUT_HEIGHT),
        )
    }

    fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        roots: List<FileRootPacket>,
    ) {
        resolveResult()
        setVisible(true)
        if (roots.isEmpty() && !prefilled) {
            // A sensible first root: the whole server folder, read-only.
            prefilled = true
            if (nameField.value.isEmpty() && pathField.value.isEmpty()) nameField.setValue("Server")
        }
        VenusControls.sectionHeader(
            g,
            font,
            "File roots",
            bounds.x,
            bounds.y + 2,
            "Folders inside the server folder that the panel can open",
            bounds.width,
        )
        val list = list ?: return
        list.render(g, mouseX, mouseY, roots.size, scrollbarForList(list) { roots.size }, "No roots yet. Add the first one below.") {
            index,
            row,
            hovered,
            ->
            val root = roots[index]
            val rb = row.inset(0, 1)
            if (root.id == editingId) {
                VenusDraw.roundRect(g, rb, VenusDraw.withAlpha(VenusTheme.ACTIVE, 0.8f))
                VenusDraw.roundRect(g, Bounds(rb.x + 1, rb.y + 4, 2, rb.height - 8), VenusTheme.ACCENT, 1)
            } else if (hovered) {
                VenusDraw.roundRect(g, rb, VenusTheme.HOVER)
            }
            val textY = rb.y + (rb.height - font.lineHeight) / 2 + 1
            VenusIcons.draw(
                g,
                "folder",
                rb.x + 8,
                rb.centerY - VenusIcons.SIZE / 2,
                if (root.available) VenusTheme.ACCENT else VenusTheme.DANGER,
            )
            val mode =
                when {
                    !root.available -> "Folder missing"
                    root.writable -> "Writable"
                    else -> "Read-only"
                }
            val modeW = font.width(mode)
            val labelW =
                VenusDraw
                    .textTruncated(
                        g,
                        font,
                        root.label,
                        rb.x + 22,
                        textY,
                        rb.width / 3,
                        VenusTheme.TEXT,
                        false,
                    ).let(font::width)
            VenusDraw.textTruncated(
                g,
                font,
                root.path ?: "",
                rb.x + 22 + labelW + 8,
                textY,
                rb.width - 22 - labelW - 8 - modeW - 16,
                VenusTheme.TEXT_DISABLED,
                false,
            )
            VenusDraw.textRight(
                g,
                font,
                mode,
                rb.right - 8,
                textY,
                when {
                    !root.available -> VenusTheme.DANGER
                    root.writable -> VenusTheme.ACCENT_2
                    else -> VenusTheme.TEXT_MUTED
                },
                false,
            )
        }

        val labelY = nameField.bounds.y - 11
        VenusDraw.text(g, font, if (editingId == null) "New root" else "Edit root", bounds.x, labelY, VenusTheme.TEXT_MUTED, false)
        VenusDraw.text(g, font, "Folder", pathField.bounds.x, labelY, VenusTheme.TEXT_MUTED, false)
        nameField.renderBackground(g, mouseX, mouseY)
        pathField.renderBackground(g, mouseX, mouseY)
        val modeArea =
            Bounds(pathField.bounds.right + 6, pathField.bounds.y, bounds.right - pathField.bounds.right - 6, pathField.bounds.height)
        modeBounds = VenusControls.segmented(g, font, modeArea, MODES, if (writable) 1 else 0, modeThumb, hovers, mouseX, mouseY)

        val y = bounds.bottom - 24
        val buttons = linkedMapOf<String, Bounds>()
        if (roots.any { it.available }) buttons["Done"] = Bounds(bounds.x, y, 64, 22)
        val save = Bounds(bounds.right - 76, y, 76, 22)
        val newRoot = Bounds(save.x - 64, y, 60, 22)
        val remove = Bounds(newRoot.x - 76, y, 72, 22)
        buttons["Save"] = save
        buttons["New"] = newRoot
        buttons["Remove"] = remove
        buttons["Done"]?.let { drawButton(g, font, it, "Done", mouseX, mouseY, VenusControls.Style.GHOST) }
        drawButton(g, font, remove, "Remove", mouseX, mouseY, VenusControls.Style.DANGER, enabled = editingId != null)
        drawButton(g, font, newRoot, "New", mouseX, mouseY, VenusControls.Style.SECONDARY, enabled = editingId != null)
        drawButton(g, font, save, if (editingId == null) "Add" else "Save", mouseX, mouseY, VenusControls.Style.PRIMARY)
        buttonBounds = buttons
    }

    fun mouseClicked(
        x: Int,
        y: Int,
        roots: List<FileRootPacket>,
    ): Boolean {
        modeBounds.indexOfFirst { it.contains(x, y) }.takeIf { it >= 0 }?.let {
            writable = it == 1
            return true
        }
        buttonBounds.entries.firstOrNull { it.value.contains(x, y) }?.let {
            handleButton(it.key, roots)
            return true
        }
        val index = list?.hitTest(x, y, roots.size) ?: -1
        if (index >= 0) {
            val root = roots[index]
            editingId = root.id
            nameField.setValue(root.label)
            pathField.setValue(root.path.orEmpty())
            writable = root.writable
            return true
        }
        return false
    }

    fun mouseScrolled(
        x: Int,
        y: Int,
        scrollY: Double,
        count: Int,
    ): Boolean {
        val list = list ?: return false
        if (!list.bounds.contains(x, y)) return false
        list.scroll(if (scrollY > 0) -1 else 1, count)
        return true
    }

    private fun handleButton(
        name: String,
        roots: List<FileRootPacket>,
    ) {
        when (name) {
            "Done" -> {
                clearForm()
                onClose()
            }
            "New" -> clearForm()
            "Remove" -> {
                val root = roots.firstOrNull { it.id == editingId } ?: return
                confirm(
                    "Remove root",
                    "Stop showing ${root.label} in the panel? The files stay on the server.",
                    { send("remove", root.id, root.label, root.path.orEmpty(), root.writable) },
                    ModalKind.WARN,
                )
            }
            "Save" -> {
                val label = nameField.value.trim()
                if (label.isEmpty()) {
                    toast(ToastKind.WARN, "Name needed", "Give the root a name to show in the panel.")
                    return
                }
                val wasWritable = roots.firstOrNull { it.id == editingId }?.writable == true
                val save = { send("save", editingId, label, pathField.value.trim(), writable) }
                if (writable && !wasWritable) {
                    val folder = pathField.value.trim().ifEmpty { "the server folder" }
                    confirm(
                        "Writable root",
                        "Approved panel users will be able to change, upload and delete files in $folder. Continue?",
                        save,
                        ModalKind.WARN,
                    )
                } else {
                    save()
                }
            }
        }
    }

    private fun send(
        action: String,
        id: String?,
        label: String,
        path: String,
        writable: Boolean,
    ) {
        runCatching { saveRoot(action, id, label, path, writable) }
            .onSuccess {
                pendingRequest = it
                pendingWasAdd = action == "save" && id == null || action == "remove"
            }.onFailure { toast(ToastKind.DANGER, "Could not save root", it.message ?: "Invalid root") }
    }

    private fun resolveResult() {
        val result = SessionState.latestFileActionResult ?: return
        if (result.requestId != pendingRequest || result.requestId == handledRequest) return
        handledRequest = result.requestId
        if (result.success) {
            toast(ToastKind.SUCCESS, "Roots saved", "The server updated its file roots.")
            if (pendingWasAdd) clearForm()
            requestRoots()
        } else {
            toast(ToastKind.DANGER, "Could not save root", result.message)
        }
    }

    private fun clearForm() {
        editingId = null
        writable = false
        nameField.setValue("")
        pathField.setValue("")
    }

    private fun drawButton(
        g: GuiGraphicsExtractor,
        font: Font,
        button: Bounds,
        label: String,
        mouseX: Int,
        mouseY: Int,
        style: VenusControls.Style,
        enabled: Boolean = true,
    ) {
        VenusControls.button(g, font, button, label, hovers.value("root:$label", button.contains(mouseX, mouseY)), style, enabled)
    }

    private companion object {
        val MODES = listOf("Read-only", "Writable")
    }
}
