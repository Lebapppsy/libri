package libri.app.kit

import android.graphics.Rect
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.accessibility.AccessibilityNodeProvider

/**
 * TalkBack's view of a control that draws several targets itself (the tabs, the choice boxes): a node for each, picked
 * by a double tap as by a finger's tap. On the platform's own provider (the project takes no AndroidX). The view returns
 * it from getAccessibilityNodeProvider and passes its hover events to [hover]. Main thread.
 */
class DrawnTargets(private val host: View, private val targets: Targets) : AccessibilityNodeProvider() {
    interface Targets {
        fun count(): Int
        fun label(i: Int): String
        /** Where target `i` is, in the view's pixels. */
        fun bounds(i: Int, out: Rect)
        fun role(i: Int): String = Part.ROLE_BUTTON
        /** On or off for a choice; null for a target that is neither. */
        fun checked(i: Int): Boolean? = null
        /** A double tap: what a tap on target `i` does. True when it did something. */
        fun pick(i: Int): Boolean
        /** What the whole control is to TalkBack (a row of tabs, a group of choices). */
        fun hostRole(): String = "android.view.View"
    }

    private var focused = NONE
    private var hovered = NONE
    private val rect = Rect()
    private val location = IntArray(2)

    private val manager: AccessibilityManager get() = host.context.getSystemService(AccessibilityManager::class.java)

    override fun createAccessibilityNodeInfo(virtualViewId: Int): AccessibilityNodeInfo? {
        val n = targets.count()
        if (virtualViewId == HOST) {
            val info = AccessibilityNodeInfo(host)
            host.onInitializeAccessibilityNodeInfo(info)
            info.className = targets.hostRole()
            info.collectionInfo = AccessibilityNodeInfo.CollectionInfo(1, n, false)
            for (i in 0 until n) info.addChild(host, i)
            return info
        }
        if (virtualViewId !in 0 until n) return null
        val i = virtualViewId
        val info = AccessibilityNodeInfo(host, i)
        info.setParent(host)
        info.packageName = host.context.packageName
        info.className = targets.role(i)
        info.text = targets.label(i)
        val on = targets.checked(i)
        if (on != null) {
            info.isCheckable = true
            info.isChecked = on
            info.isSelected = on
        }
        info.collectionItemInfo = AccessibilityNodeInfo.CollectionItemInfo(0, 1, i, 1, false, on == true)
        info.isEnabled = host.isEnabled
        info.isClickable = true
        info.isVisibleToUser = true
        info.isAccessibilityFocused = focused == i
        info.addAction(AccessibilityAction.ACTION_CLICK)
        info.addAction(if (focused == i) AccessibilityAction.ACTION_CLEAR_ACCESSIBILITY_FOCUS else AccessibilityAction.ACTION_ACCESSIBILITY_FOCUS)
        targets.bounds(i, rect)
        host.getLocationOnScreen(location)
        rect.offset(location[0], location[1])
        info.setBoundsInScreen(rect)
        return info
    }

    override fun performAction(virtualViewId: Int, action: Int, arguments: Bundle?): Boolean {
        if (virtualViewId == HOST) return host.performAccessibilityAction(action, arguments)
        if (virtualViewId !in 0 until targets.count()) return false
        return when (action) {
            AccessibilityNodeInfo.ACTION_CLICK -> {
                val done = targets.pick(virtualViewId)
                if (done) { send(virtualViewId, AccessibilityEvent.TYPE_VIEW_CLICKED); changed() }
                done
            }
            AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS -> {
                if (focused == virtualViewId) return false
                val before = focused
                focused = virtualViewId
                if (before != NONE) send(before, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED)
                send(virtualViewId, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
                true
            }
            AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS -> {
                if (focused != virtualViewId) return false
                focused = NONE
                send(virtualViewId, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED)
                true
            }
            else -> false
        }
    }

    /** Touch exploration: the target under the finger is entered. True when the finger is on one. */
    fun hover(event: MotionEvent): Boolean {
        if (!manager.isTouchExplorationEnabled) return false
        var at = NONE
        if (event.actionMasked == MotionEvent.ACTION_HOVER_ENTER || event.actionMasked == MotionEvent.ACTION_HOVER_MOVE) {
            for (i in 0 until targets.count()) {
                targets.bounds(i, rect)
                if (rect.contains(event.x.toInt(), event.y.toInt())) { at = i; break }
            }
        }
        if (at != hovered) {
            val before = hovered
            hovered = at
            if (at != NONE) send(at, AccessibilityEvent.TYPE_VIEW_HOVER_ENTER)
            if (before != NONE) send(before, AccessibilityEvent.TYPE_VIEW_HOVER_EXIT)
        }
        return at != NONE
    }

    /** The targets or their states changed: TalkBack reads them again. */
    fun changed() {
        if (!manager.isEnabled) return
        val event = AccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
        event.contentChangeTypes = AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE
        event.packageName = host.context.packageName
        event.setSource(host)
        host.parent?.requestSendAccessibilityEvent(host, event)
    }

    private fun send(virtualViewId: Int, type: Int) {
        if (!manager.isEnabled) return
        val parent = host.parent ?: return
        val event = AccessibilityEvent(type)
        event.packageName = host.context.packageName
        event.className = targets.role(virtualViewId)
        event.text.add(targets.label(virtualViewId))
        targets.checked(virtualViewId)?.let { event.isChecked = it }
        event.setSource(host, virtualViewId)
        parent.requestSendAccessibilityEvent(host, event)
    }

    private companion object {
        const val HOST = AccessibilityNodeProvider.HOST_VIEW_ID
        const val NONE = Int.MIN_VALUE
    }
}
