package skyfall

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo as Node
import java.util.ArrayDeque

// One observation and its Android handles. Never cache handles across model calls.
internal class PhoneScreen
private constructor(val frame: Frame, private val nodes: List<Node>, private val scroller: Node?) {
    fun activate(step: Step): Boolean {
        val index = requireNotNull(step.node) - 1
        val control = frame.controls?.getOrNull(index)
        val node = nodes.getOrNull(index)
        if (
            node == null ||
                control == null ||
                control.label != step.control ||
                !node.refresh() ||
                !node.isVisibleToUser ||
                !node.isEnabled ||
                node.isPassword
        )
            throw Notice("Control changed. Stopped.")
        val action =
            when (step.kind) {
                "tap" -> Node.ACTION_CLICK
                "hold" -> Node.ACTION_LONG_CLICK
                else -> throw Notice("Invalid control action.")
            }
        // A rejected action must never turn into a second, blind coordinate tap.
        return node.performAction(action)
    }

    fun scroll(up: Boolean) =
        scroller?.performAction(
            if (up) Node.ACTION_SCROLL_BACKWARD else Node.ACTION_SCROLL_FORWARD
        ) == true

    companion object {
        private fun clean(text: CharSequence?) =
            text?.take(160)?.toString().orEmpty().replace(Regex("[\\p{Cc}\\p{Cf}\\s]+"), " ").trim()

        fun read(root: Node, display: Rect, target: String): PhoneScreen {
            val controls = mutableListOf<Control>()
            val handles = mutableListOf<Node>()
            val samples = mutableListOf<Int>()
            var scroller: Node? = null
            // Also handle rows whose text is a non-clickable child of a clickable container.
            val queue = ArrayDeque<Pair<Node, Node?>>()
            queue.add(root to null)
            var visited = 0
            while (queue.isNotEmpty() && visited++ < 512 && controls.size < 96) {
                val (node, parent) = queue.removeFirst()
                if (node.isPassword) {
                    if (node.isVisibleToUser) throw Notice("Password screen blocked.")
                    continue
                }
                val visible = node.isVisibleToUser
                val editable = node.isEditable
                val clickable =
                    visible && node.isEnabled && (node.isClickable || node.isLongClickable)
                val owner = if (clickable || editable) node else parent
                if (visible && node.isScrollable && node.isEnabled && scroller == null)
                    scroller = node
                // Keep editable values out of provider prompts and read-aloud output.
                if (!editable) {
                    for (i in 0 until minOf(node.childCount, 512 - visited - queue.size)) {
                        node.getChild(i)?.let { queue.add(it to owner) }
                    }
                }
                if (!visible) continue
                val label =
                    if (editable) {
                        clean(node.hintText).ifBlank { "Text field" }
                    } else clean(node.text).ifBlank { clean(node.contentDescription) }
                if (label.isEmpty()) continue
                val handle = owner ?: node
                val rect = Rect()
                handle.getBoundsInScreen(rect)
                if (!rect.intersect(display)) continue
                fun x(v: Int) = ((v - display.left) * 1000 / display.width()).coerceIn(0, 1000)
                fun y(v: Int) = ((v - display.top) * 1000 / display.height()).coerceIn(0, 1000)
                val box = Mark("box", x(rect.left), y(rect.top), x(rect.right), y(rect.bottom))
                val enabled = node.isEnabled && handle.isEnabled
                val item =
                    Control(
                        label,
                        box,
                        enabled && handle.isClickable,
                        enabled && handle.isLongClickable,
                        editable && enabled,
                        node.isFocused,
                        node.isSelected || handle.isSelected,
                        if (handle.isCheckable) handle.isChecked else null,
                    )
                if (controls.any { it == item }) continue
                controls += item
                handles += handle
                samples += handle.hashCode()
                samples += if (editable) node.text?.toString().hashCode() else 0
            }
            return PhoneScreen(
                Frame(target, byteArrayOf(), samples.toIntArray(), controls),
                handles,
                scroller,
            )
        }
    }
}
