package soundsculptor.mc.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;

/**
 * Button and icon button (PRD 6.2). Built on vanilla's button, which provides the hover, pressed, disabled and
 * focused looks (the focused look has a white border, PRD A-1) and Enter/Space activation.
 *
 * <p>An icon button shows only its icon; its label is used for the tooltip and the narration, so every icon has a
 * text label.
 */
public class SculptButton extends AbstractButton {
	private final Runnable onPress;
	private final Identifier icon;
	private Supplier<Component> narrationContext;
	/** The tooltip's own text, kept so a list row can add text it hides at narrow widths ({@link #tooltipExtra}). */
	private Component tooltipText;
	private Component tooltipExtra;
	private Component tooltipNarration;

	protected SculptButton(int width, int height, Component label, Identifier icon, Runnable onPress) {
		super(0, 0, width, height, label);
		this.icon = icon;
		this.onPress = onPress;
	}

	/** A text button sized to its label (at least 60 pixels wide). */
	public static SculptButton text(Component label, Runnable onPress) {
		int width = Math.max(60, net.minecraft.client.Minecraft.getInstance().font.width(label) + 16);
		return new SculptButton(width, Theme.WIDGET_HEIGHT, label, null, onPress);
	}

	/**
	 * The width of a text button that fits the widest of {@code labels} (no 60-pixel minimum): for list rows, where
	 * buttons share one width so rows line up, or switch labels (On and Off) without changing size.
	 */
	public static int widthFor(Component... labels) {
		net.minecraft.client.gui.Font font = net.minecraft.client.Minecraft.getInstance().font;
		int widest = 0;
		for (Component label : labels) {
			widest = Math.max(widest, font.width(label));
		}
		return widest + 16;
	}

	public static SculptButton text(Component label, int width, Runnable onPress) {
		return new SculptButton(width, Theme.WIDGET_HEIGHT, label, null, onPress);
	}

	/**
	 * A square icon button. {@code label} is required: it becomes the tooltip and what the narrator reads.
	 *
	 * @param icon a GUI sprite such as {@code soundsculptor:icon/mute}
	 */
	public static SculptButton icon(Identifier icon, Component label, Runnable onPress) {
		SculptButton button = new SculptButton(Theme.ICON_BUTTON_SIZE, Theme.ICON_BUTTON_SIZE, label, icon, onPress);
		button.tooltipText(label);
		return button;
	}

	/** Sets the tooltip (shown on hover, and at once on keyboard focus). */
	public SculptButton tooltipText(Component text) {
		return tooltipText(text, null);
	}

	/**
	 * Sets the tooltip, and what the narrator reads for it when that differs from its text ({@code null}: the text).
	 */
	public SculptButton tooltipText(Component text, Component narration) {
		this.tooltipText = text;
		this.tooltipNarration = narration;
		applyTooltip();
		return this;
	}

	/**
	 * Text shown under the tooltip's own, or {@code null} for none: a list row's columns it hides at a narrow width, so
	 * keyboard users still see them when the button has focus (A-1, A-4).
	 */
	public void tooltipExtra(Component extra) {
		if (java.util.Objects.equals(extra, tooltipExtra)) {
			return;
		}
		this.tooltipExtra = extra;
		applyTooltip();
	}

	private void applyTooltip() {
		Component text = tooltipExtra == null ? tooltipText
				: tooltipText == null ? tooltipExtra : Component.empty().append(tooltipText).append("\n").append(tooltipExtra);
		if (text == null) {
			setTooltip(null);
		} else if (tooltipNarration == null) {
			setTooltip(Tooltip.create(text));
		} else {
			setTooltip(Tooltip.create(text, tooltipExtra == null ? tooltipNarration
					: Component.empty().append(tooltipNarration).append(" ").append(tooltipExtra)));
		}
	}

	/** Text read before the button's own narration, e.g. the row a list button belongs to. */
	public SculptButton narrationContext(Supplier<Component> context) {
		this.narrationContext = context;
		return this;
	}

	@Override
	protected MutableComponent createNarrationMessage() {
		MutableComponent own = ownNarration();
		return narrationContext == null ? own : Component.translatable("soundsculptor.ui.in_context", narrationContext.get(), own);
	}

	/** What the button itself reads, after its context: vanilla's "Label button". */
	protected MutableComponent ownNarration() {
		return super.createNarrationMessage();
	}

	public boolean isIconButton() {
		return icon != null;
	}

	@Override
	public void onPress(InputWithModifiers input) {
		onPress.run();
	}

	// Minecraft 26.3 and older; the next method is the same for 26.4 and newer (GuiCompat).
	protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		drawContents(g);
	}

	protected void extractContents(GuiGraphicsExtractor g) {
		drawContents(g);
	}

	private void drawContents(GuiGraphicsExtractor g) {
		extractDefaultSprite(g);
		if (icon != null) {
			int x = getX() + (getWidth() - Theme.ICON_SIZE) / 2;
			int y = getY() + (getHeight() - Theme.ICON_SIZE) / 2;
			Draw.sprite(g, icon, x, y, Theme.ICON_SIZE, Theme.ICON_SIZE);
		} else {
			extractDefaultLabel(Draw.widgetLabel(g, this));
		}
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		defaultButtonNarrationText(output);
	}
}
