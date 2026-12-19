package soundsculptor.gametest.compat;

import net.minecraft.client.gui.components.AbstractWidget;

/**
 * Minecraft 26.4 version of the widget helpers. Keep the public API identical in every version's copy.
 * 26.4 made the {@code visible} field protected and added {@code isVisible} and {@code setVisible}.
 */
public final class WidgetCompat {
	private WidgetCompat() {
	}

	/** Whether {@code widget} is shown. */
	public static boolean visible(AbstractWidget widget) {
		return widget.isVisible();
	}

	/** Shows or hides {@code widget}. */
	public static void setVisible(AbstractWidget widget, boolean visible) {
		widget.setVisible(visible);
	}
}
