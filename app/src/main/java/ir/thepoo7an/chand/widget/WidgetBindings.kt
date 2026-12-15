package ir.thepoo7an.chand.widget

import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver

/**
 * The widgets this app ships, as pairs of "which receiver Android wakes" and "which widget to draw".
 *
 * Two very different callers need the same list: the repaint path (draw every widget) and the scheduler
 * (are any widgets even placed?). Keeping it in one place means a sixth widget is added once.
 */
internal object WidgetBindings {

internal data class WidgetBinding(
    val receiverClass: Class<out GlanceAppWidgetReceiver>,
    val widgetClass: Class<out GlanceAppWidget>,
    val createWidget: () -> GlanceAppWidget
)

internal val all: List<WidgetBinding> = listOf(
    WidgetBinding(
        ChandSingleWidgetReceiver::class.java,
        ChandSingleAssetWidget::class.java,
        ::ChandSingleAssetWidget
    ),
    WidgetBinding(
        ChandWidgetReceiver::class.java,
        ChandWideListWidget::class.java,
        ::ChandWideListWidget
    ),
    WidgetBinding(
        ChandCryptoWidgetReceiver::class.java,
        ChandCompactCryptoWidget::class.java,
        ::ChandCompactCryptoWidget
    ),
    WidgetBinding(
        ChandCompact2x1WidgetReceiver::class.java,
        ChandCompact2x1Widget::class.java,
        ::ChandCompact2x1Widget
    ),
    WidgetBinding(
        ChandSamsungWideRowWidgetReceiver::class.java,
        ChandSamsungWideRowWidget::class.java,
        ::ChandSamsungWideRowWidget
    ),
    WidgetBinding(
        ChandSamsungPanelWidgetReceiver::class.java,
        ChandSamsungPanelWidget::class.java,
        ::ChandSamsungPanelWidget
    ),
    WidgetBinding(
        ChandLockScreenWidgetReceiver::class.java,
        ChandLockScreenWidget::class.java,
        ::ChandLockScreenWidget
    )
)
}
