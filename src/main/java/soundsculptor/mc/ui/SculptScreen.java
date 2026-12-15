package soundsculptor.mc.ui;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import soundsculptor.core.ui.RowFlow;
import soundsculptor.core.ui.WrappedLines;
import soundsculptor.mc.compat.GuiCompat;
import soundsculptor.mc.compat.Keys;
import soundsculptor.mc.mixin.ScreenAccessor;

/**
 * Screen base (PRD 6.1, 6.2): header (title, subtitle such as the active profile, header widgets, close button),
 * tab bar, body and footer.
 *
 * <ul>
 *   <li>Focus order is reading order: widgets are added header, tabs, body, footer, each left to right and top to
 *   bottom, and Tab / Shift+Tab follow that order (PRD A-1).</li>
 *   <li>Initial focus is the first body widget, or the selected tab if the body has none.</li>
 *   <li>Ctrl+Tab and Ctrl+Shift+Tab switch tabs. The last used tab is remembered per screen type (FR-12.1).</li>
 *   <li>Esc closes the screen, through the unsaved-changes guard (FR-12.4): Save, Discard, Keep editing; Esc in
 *   that dialog keeps editing.</li>
 *   <li>Each tab says whether the game pauses behind it.</li>
 *   <li>Overlays (e.g. an open dropdown) draw above everything and trap focus until closed with Esc, a choice, or a
 *   click outside.</li>
 *   <li>Toasts: a short message for 5 seconds above the footer, with an optional Undo button, narrated once and
 *   sliding in unless reduced motion is on (FR-12.5, A-6). Ctrl+Z (Cmd+Z on Mac) presses Undo, unless a text field
 *   has focus.</li>
 * </ul>
 */
public abstract class SculptScreen extends Screen {
	/** Screen.extractBackground, for the super call in either form (GuiCompat). */
	private static final MethodHandle SUPER_EXTRACT_BACKGROUND = GuiCompat.superDraw(MethodHandles.lookup(), Screen.class, "extractBackground");

	/** Screen.extractRenderState, for the super call in either form (GuiCompat). */
	private static final MethodHandle SUPER_EXTRACT_RENDER_STATE = GuiCompat.superDraw(MethodHandles.lookup(), Screen.class, "extractRenderState");

	private int keyPresses;
	public static final int HEADER_HEIGHT = 24;
	public static final int TAB_BAR_HEIGHT = Theme.WIDGET_HEIGHT;
	public static final int FOOTER_HEIGHT = 28;
	private static final int MAX_TAB_WIDTH = 100;
	private static final Identifier CLOSE_ICON = Identifier.fromNamespaceAndPath("soundsculptor", "icon/close");
	private static final Map<Class<?>, Integer> LAST_TAB = new HashMap<>();

	/** A tab: its title, and whether the game pauses while it is open (single player). */
	public record Tab(Component title, boolean pausesGame) {
	}

	protected final Screen parent;
	private int currentTab;
	private final List<SculptTabButton> tabButtons = new ArrayList<>();
	private final List<AbstractWidget> bodyWidgets = new ArrayList<>();
	private final List<Body.Label> labels = new ArrayList<>();
	private Body body;

	private final List<AbstractWidget> overlayWidgets = new ArrayList<>();
	private boolean overlayOpen;
	private int overlayX;
	private int overlayY;
	private int overlayWidth;
	private int overlayHeight;
	private Runnable overlayClosed;

	private Toast toast;

	protected SculptScreen(Component title, Screen parent) {
		super(title);
		this.parent = parent;
		this.currentTab = LAST_TAB.getOrDefault(getClass(), 0);
	}

	// ---- What subclasses provide ----

	protected abstract List<Tab> tabs();

	/** Adds the widgets of tab {@code index} to the body, in reading order. */
	protected abstract void buildTab(int index, Body body);

	/** Widgets shown in the header, left of the close button (e.g. the Bypass toggle). */
	protected void addHeaderWidgets(List<AbstractWidget> header) {
	}

	/** Buttons shown in the footer, right-aligned (e.g. Save, Cancel, Help). */
	protected void addFooterWidgets(List<AbstractWidget> footer) {
	}

	/** Text after the title in the header (e.g. "Profile: play.example.net"), or null. */
	protected Component headerSubtitle() {
		return null;
	}

	protected boolean hasUnsavedChanges() {
		return false;
	}

	/**
	 * Saves the unsaved changes. Returns false if they cannot be saved (invalid input); the screen then stays open
	 * with its errors shown.
	 */
	protected boolean saveChanges() {
		return true;
	}

	protected void discardChanges() {
	}

	// ---- Public state (used by tests) ----

	public int currentTab() {
		return currentTab;
	}

	/** Height of the tab bar: none when the screen has a single tab. */
	protected int tabBarHeight() {
		return tabs().size() > 1 ? TAB_BAR_HEIGHT : 0;
	}

	public List<SculptTabButton> tabButtons() {
		return tabButtons;
	}

	public List<AbstractWidget> bodyWidgets() {
		return bodyWidgets;
	}

	public Body body() {
		return body;
	}

	public void selectTab(int index) {
		int count = tabs().size();
		currentTab = Math.floorMod(index, count);
		LAST_TAB.put(getClass(), currentTab);
		rebuildWidgets();
		// After switching tabs, keep focus on the tab bar so Ctrl+Tab and Tab continue from there.
		if (!tabButtons.isEmpty()) {
			setInitialFocus(tabButtons.get(currentTab));
		}
	}

	/**
	 * Moves keyboard focus along a path that starts at one of this screen's widgets (e.g. a list, then a row, then a
	 * button), unfocusing the old path. Vanilla's focus paths start at the screen, so the screen is added here.
	 */
	public void focusPath(ComponentPath pathFromChild) {
		changeFocus(ComponentPath.path(this, pathFromChild));
	}

	// ---- Overlays ----

	/**
	 * Shows widgets in a panel above the screen. Until it closes, only these widgets get input and focus.
	 *
	 * @param onClosed runs after the overlay closes for any reason (e.g. to return focus to the widget that opened it)
	 */
	public void openOverlay(int x, int y, int panelWidth, int panelHeight, List<? extends AbstractWidget> widgets,
			AbstractWidget initialFocus, Runnable onClosed) {
		while (overlayOpen) {
			closeOverlay();
		}
		overlayX = x;
		overlayY = y;
		overlayWidth = panelWidth;
		overlayHeight = panelHeight;
		overlayClosed = onClosed;
		overlayOpen = true;
		for (AbstractWidget widget : widgets) {
			overlayWidgets.add(addRenderableWidget(widget));
		}
		setFocused(initialFocus);
	}

	/**
	 * Like {@link #openOverlay}, but over the pop-up that is open, which comes back when this one closes: a dropdown's
	 * list inside a pop-up (the Cues pop-up, FR-7). With no pop-up open it is {@link #openOverlay}. Until it closes only
	 * its widgets take input; the pop-up under it stays drawn.
	 */
	public void openNestedOverlay(int x, int y, int panelWidth, int panelHeight, List<? extends AbstractWidget> widgets,
			AbstractWidget initialFocus, Runnable onClosed) {
		if (!overlayOpen) {
			openOverlay(x, y, panelWidth, panelHeight, widgets, initialFocus, onClosed);
			return;
		}
		outerOverlays.add(new Layer(new ArrayList<>(overlayWidgets), overlayX, overlayY, overlayWidth, overlayHeight, overlayClosed,
				overlayBackdrop));
		overlayWidgets.clear();
		// Drawn after the pop-up's widgets and before the new ones, so its panel covers the pop-up under it.
		overlayBackdrop = addDrawnOnly(new Backdrop(x, y, panelWidth, panelHeight));
		overlayX = x;
		overlayY = y;
		overlayWidth = panelWidth;
		overlayHeight = panelHeight;
		overlayClosed = onClosed;
		for (AbstractWidget widget : widgets) {
			overlayWidgets.add(addRenderableWidget(widget));
		}
		setFocused(initialFocus);
	}

	/** Closes the pop-up on top; a pop-up it was opened over ({@link #openNestedOverlay}) takes input again. */
	public void closeOverlay() {
		if (!overlayOpen) {
			return;
		}
		for (AbstractWidget widget : overlayWidgets) {
			removeWidget(widget);
		}
		overlayWidgets.clear();
		if (overlayBackdrop != null) {
			removeWidget(overlayBackdrop);
			overlayBackdrop = null;
		}
		Runnable closed = overlayClosed;
		overlayClosed = null;
		if (outerOverlays.isEmpty()) {
			overlayOpen = false;
		} else {
			Layer under = outerOverlays.remove(outerOverlays.size() - 1);
			overlayWidgets.addAll(under.widgets());
			overlayX = under.x();
			overlayY = under.y();
			overlayWidth = under.width();
			overlayHeight = under.height();
			overlayClosed = under.closed();
			overlayBackdrop = under.backdrop();
		}
		if (closed != null) {
			closed.run();
		}
	}

	/** A pop-up under the one on top: its widgets, panel and what runs when it closes. */
	private record Layer(List<AbstractWidget> widgets, int x, int y, int width, int height, Runnable closed, Backdrop backdrop) {
	}

	private final List<Layer> outerOverlays = new ArrayList<>();
	/** The panel of a pop-up opened over another one; {@code null} for the bottom pop-up, drawn by {@link #drawLayers}. */
	private Backdrop overlayBackdrop;

	/** A nested pop-up's panel: a renderable only, never focused or clicked. */
	private static final class Backdrop extends AbstractWidget {
		Backdrop(int x, int y, int width, int height) {
			super(x, y, width, height, Component.empty());
			this.active = false;
		}

		// Minecraft 26.3 and older; the next method is the same for 26.4 and newer (GuiCompat).
		protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
			drawWidget(g);
		}

		protected void extractWidgetRenderState(GuiGraphicsExtractor g) {
			drawWidget(g);
		}

		private void drawWidget(GuiGraphicsExtractor g) {
			Draw.fill(g, getX() - 1, getY() - 1, getWidth() + 2, getHeight() + 2, Theme.SEPARATOR);
			Draw.fill(g, getX(), getY(), getWidth(), getHeight(), Theme.TOAST);
		}

		@Override
		protected void updateWidgetNarration(net.minecraft.client.gui.narration.NarrationElementOutput output) {
		}
	}

	/**
	 * Adds something that is drawn, in order with the widgets, but never focused or clicked: what
	 * {@code addRenderableOnly} did until 26.3 (ScreenAccessor).
	 */
	private <T extends Renderable> T addDrawnOnly(T drawn) {
		((ScreenAccessor) this).soundsculptor$renderables().add(drawn);
		return drawn;
	}

	/** The toast and pop-up layer ({@link #drawLayers}), in both forms of Minecraft's drawing method (GuiCompat). */
	private final class Layers implements Renderable {
		// Minecraft 26.3 and older; the next method is the same for 26.4 and newer.
		public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
			drawLayers(g, mouseX, mouseY, partialTick);
		}

		public void extractRenderState(GuiGraphicsExtractor g) {
			drawLayers(g, GuiCompat.mouseX(g), GuiCompat.mouseY(g), GuiCompat.partialTick(g));
		}
	}

	public boolean hasOverlay() {
		return overlayOpen;
	}

	/**
	 * Opens {@code screen} (a dialog) over this one and keeps the open pop-up, with its widgets, values and focus, for
	 * when this screen comes back. Without this, coming back lays the screen out again and drops the pop-up. Used by the
	 * boost question (FR-5.4) asked from inside a Level pop-up.
	 */
	public void showKeepingPopup(Screen screen) {
		keptOverlay = overlayOpen;
		keptFocus = getFocused() instanceof AbstractWidget widget && overlayWidgets.contains(widget) ? widget : null;
		minecraft.gui.setScreen(screen);
	}

	/**
	 * True while {@link #buildTab} runs for a layout that will put a kept pop-up back ({@link #showKeepingPopup}), so a
	 * screen does not finish the pop-up's work as it would when a relayout drops it.
	 */
	protected boolean restoringPopup() {
		return restoringPopup;
	}

	private boolean restoringPopup;

	/** Set by {@link #showKeepingPopup}: the next layout puts the pop-up back. */
	private boolean keptOverlay;
	private AbstractWidget keptFocus;

	/** The open pop-up's panel, or {@code null} when none is open. */
	public ScreenRectangle overlayArea() {
		return overlayOpen ? new ScreenRectangle(overlayX, overlayY, overlayWidth, overlayHeight) : null;
	}

	public List<AbstractWidget> overlayWidgets() {
		return overlayWidgets;
	}

	/** While an overlay is open, only its widgets take input (focus is trapped in it). */
	@Override
	public List<? extends GuiEventListener> children() {
		return hasOverlay() ? overlayWidgets : super.children();
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (hasOverlay() && !(event.x() >= overlayX && event.x() < overlayX + overlayWidth
				&& event.y() >= overlayY && event.y() < overlayY + overlayHeight)) {
			closeOverlay();
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	// ---- Toasts ----

	public static final long TOAST_MILLIS = 5000;
	private static final long TOAST_SLIDE_MILLIS = 150;
	private static final int TOAST_WIDTH = 220;

	/** Shows a toast for 5 seconds, replacing any current one. {@code undo} may be null for no Undo button. */
	public void showToast(Component message, Runnable undo) {
		showToast(message, undo, null);
	}

	/**
	 * Shows a toast with Undo. {@code onHold} hears {@code true} when the Undo button gets keyboard focus (the toast
	 * then stays) and {@code false} when it loses it, so the action's own countdown can pause too.
	 */
	public void showToast(Component message, Runnable undo, Consumer<Boolean> onHold) {
		dismissToast();
		toast = new Toast(message, undo, onHold);
		addToastWidgets();
		if (minecraft.getNarrator().isActive()) {
			minecraft.getNarrator().saySystemQueued(message);
		}
		toast.announcements++;
	}

	public void dismissToast() {
		if (toast == null) {
			return;
		}
		if (toast.undoButton != null) {
			removeWidget(toast.undoButton);
		}
		toast = null;
	}

	public Toast toast() {
		return toast;
	}

	private void addToastWidgets() {
		if (toast.undo != null) {
			Component message = toast.message;
			toast.undoButton = addRenderableWidget(SculptButton.text(Component.translatable("soundsculptor.ui.undo"), this::pressUndo)
					.narrationContext(() -> message));
			toast.layout();
		}
	}

	/** Undoes the toast's action and closes the toast. Does nothing if the toast has no Undo. */
	public void pressUndo() {
		if (toast == null || toast.undo == null) {
			return;
		}
		Runnable undo = toast.undo;
		dismissToast();
		undo.run();
	}

	@Override
	public void tick() {
		super.tick();
		if (toast != null && toast.onHold != null && toast.undoButton != null) {
			boolean held = toast.undoButton.isFocused();
			if (held != toast.held) {
				toast.held = held;
				toast.onHold.accept(held);
			}
		}
		// A toast stays while its Undo button has keyboard focus, so focus is never pulled away mid-use.
		if (toast != null && toast.ageMillis() > TOAST_MILLIS && (toast.undoButton == null || !toast.undoButton.isFocused())) {
			dismissToast();
		}
	}

	/** A toast message with optional Undo (PRD 6.2). */
	public final class Toast {
		private final Component message;
		private final Runnable undo;
		private final Consumer<Boolean> onHold;
		private final long shownAt = Util.getMillis();
		private SculptButton undoButton;
		private int announcements;
		private boolean held;

		private Toast(Component message, Runnable undo, Consumer<Boolean> onHold) {
			this.message = message;
			this.undo = undo;
			this.onHold = onHold;
		}

		public Component message() {
			return message;
		}

		public SculptButton undoButton() {
			return undoButton;
		}

		/** How many times the narrator was asked to read it (PRD: once). */
		public int announcements() {
			return announcements;
		}

		long ageMillis() {
			return Util.getMillis() - shownAt;
		}

		/** Pixels the toast is still shifted right while sliding in; 0 with reduced motion. */
		public int slideOffset() {
			if (UiSettings.reducedMotion) {
				return 0;
			}
			double progress = Math.min(1.0, ageMillis() / (double) TOAST_SLIDE_MILLIS);
			return (int) Math.round((1.0 - progress) * (TOAST_WIDTH + Theme.PADDING));
		}

		public int width() {
			return Math.min(TOAST_WIDTH, SculptScreen.this.width - 2 * Theme.PADDING);
		}

		public int height() {
			return Theme.WIDGET_HEIGHT + 4;
		}

		public int x() {
			return SculptScreen.this.width - Theme.PADDING - width() + slideOffset();
		}

		/**
		 * Above the footer, or, when that place is under an open pop-up, just above the pop-up (or below it if there is
		 * no room above), so a message about what the player did in the pop-up is seen.
		 */
		public int y() {
			int y = SculptScreen.this.height - FOOTER_HEIGHT - Theme.PADDING - height();
			if (!overlayOpen || y >= overlayY + overlayHeight || y + height() <= overlayY
					|| x() >= overlayX + overlayWidth || x() + width() <= overlayX) {
				return y;
			}
			int above = overlayY - Theme.GAP - height();
			return above >= 0 ? above : overlayY + overlayHeight + Theme.GAP;
		}

		private void layout() {
			if (undoButton != null) {
				undoButton.setPosition(x() + width() - undoButton.getWidth() - 2, y() + 2);
			}
		}

		private void draw(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
			layout();
			int h = Theme.WIDGET_HEIGHT + 4;
			Draw.fill(g, x() - 1, y() - 1, width() + 2, h + 2, Theme.SEPARATOR);
			Draw.fill(g, x(), y(), width(), h, Theme.TOAST);
			int textWidth = width() - 8 - (undoButton == null ? 0 : undoButton.getWidth() + Theme.GAP);
			Draw.truncatedText(g, font, message.getString(), x() + 6, y() + (h - font.lineHeight) / 2 + 1, textWidth, Theme.TEXT);
		}
	}

	private void drawLayers(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		if (overlayOpen) {
			// Dim everything behind the pop-up: its buttons cannot be pressed (a click outside only closes the pop-up). With
			// one pop-up over another, this is the bottom one's panel; the one on top draws its own (Backdrop).
			Draw.fill(g, 0, 0, width, height, Theme.SCRIM);
			Layer bottom = outerOverlays.isEmpty() ? null : outerOverlays.get(0);
			int x = bottom == null ? overlayX : bottom.x();
			int y = bottom == null ? overlayY : bottom.y();
			int w = bottom == null ? overlayWidth : bottom.width();
			int h = bottom == null ? overlayHeight : bottom.height();
			Draw.fill(g, x - 1, y - 1, w + 2, h + 2, Theme.SEPARATOR);
			Draw.fill(g, x, y, w, h, Theme.TOAST);
		}
		// Last, so it is above the dimming and clear of the pop-up (Toast.y), and its Undo button (a widget) above it.
		if (toast != null) {
			toast.draw(g, mouseX, mouseY, partialTick);
		}
	}

	// ---- Layout ----

	@Override
	protected void init() {
		List<Tab> tabs = tabs();
		currentTab = Math.min(currentTab, tabs.size() - 1);
		tabButtons.clear();
		bodyWidgets.clear();
		labels.clear();
		// init() runs after the widget list was cleared (resize, tab switch): drop any overlay without callbacks, unless
		// it was kept for a dialog (showKeepingPopup); it is added back last, as openOverlay adds it.
		List<AbstractWidget> kept = keptOverlay ? new ArrayList<>(overlayWidgets) : List.of();
		Runnable keptClosed = keptOverlay ? overlayClosed : null;
		keptOverlay = false;
		restoringPopup = !kept.isEmpty();
		overlayWidgets.clear();
		overlayOpen = false;
		overlayClosed = null;
		outerOverlays.clear();
		overlayBackdrop = null;

		// Header, right-aligned: subclass widgets, then the close button.
		List<AbstractWidget> header = new ArrayList<>();
		addHeaderWidgets(header);
		header.add(SculptButton.icon(CLOSE_ICON, Component.translatable("soundsculptor.ui.close"), this::onClose));
		placeRow(header, width - Theme.PADDING, (HEADER_HEIGHT - Theme.WIDGET_HEIGHT) / 2);

		// Tab bar (not shown for a single tab, e.g. an editor).
		int[] tabWidths = tabWidths(tabs);
		int tabX = Theme.PADDING;
		for (int i = 0; tabs.size() > 1 && i < tabs.size(); i++) {
			int index = i;
			SculptTabButton button = new SculptTabButton(tabWidths[i], tabs.get(i).title(), i, tabs.size(), i == currentTab, () -> selectTab(index));
			button.setPosition(tabX, HEADER_HEIGHT);
			tabButtons.add(addRenderableWidget(button));
			tabX += tabWidths[i];
		}

		// Body.
		int bodyTop = HEADER_HEIGHT + tabBarHeight() + Theme.PADDING;
		int bodyBottom = height - FOOTER_HEIGHT - Theme.PADDING;
		body = new Body(Theme.PADDING, bodyTop, width - 2 * Theme.PADDING, bodyBottom - bodyTop);
		buildTab(currentTab, body);
		for (AbstractWidget widget : body.widgets()) {
			bodyWidgets.add(addRenderableWidget(widget));
		}
		labels.addAll(body.labels());

		// Footer, right-aligned.
		List<AbstractWidget> footer = new ArrayList<>();
		addFooterWidgets(footer);
		placeRow(footer, width - Theme.PADDING, height - FOOTER_HEIGHT + (FOOTER_HEIGHT - Theme.WIDGET_HEIGHT) / 2);

		// Toast and overlay panels: one layer added after all base widgets, so it draws above them and below the
		// toast's and overlay's own buttons, which are added later.
		addDrawnOnly(new Layers());

		// A toast outlives a relayout; add its button back.
		if (toast != null) {
			addToastWidgets();
		}
		restoringPopup = false;
		if (!kept.isEmpty()) {
			overlayOpen = true;
			overlayClosed = keptClosed;
			for (AbstractWidget widget : kept) {
				overlayWidgets.add(addRenderableWidget(widget));
			}
		}
	}

	/** Vanilla calls this after {@link #init()}: focus the first body widget, or the selected tab. */
	@Override
	protected void setInitialFocus() {
		if (overlayOpen && !overlayWidgets.isEmpty()) {
			// A pop-up kept through a dialog: focus goes back where it was in it.
			AbstractWidget focus = keptFocus != null && overlayWidgets.contains(keptFocus) ? keptFocus : overlayWidgets.get(0);
			keptFocus = null;
			setInitialFocus(focus);
			return;
		}
		if (!bodyWidgets.isEmpty() || !tabButtons.isEmpty()) {
			setInitialFocus(bodyWidgets.isEmpty() ? tabButtons.get(currentTab) : bodyWidgets.get(0));
		}
	}

	/**
	 * Tab widths: each tab gets its text's width plus padding, and spare room is shared equally up to
	 * {@value #MAX_TAB_WIDTH} per tab, so a long title ("Sound Sets") is not cut off just because every tab got the
	 * same share. If the titles do not fit even so, every tab shrinks in proportion.
	 */
	private int[] tabWidths(List<Tab> tabs) {
		int available = width - 2 * Theme.PADDING;
		int[] widths = new int[tabs.size()];
		int natural = 0;
		for (int i = 0; i < tabs.size(); i++) {
			widths[i] = font.width(tabs.get(i).title()) + 2 * TAB_TEXT_PADDING;
			natural += widths[i];
		}
		if (natural > available) {
			for (int i = 0; i < widths.length; i++) {
				widths[i] = widths[i] * available / natural;
			}
			return widths;
		}
		int spare = available - natural;
		for (int i = 0; i < widths.length; i++) {
			widths[i] = Math.max(widths[i], Math.min(MAX_TAB_WIDTH, widths[i] + spare / widths.length));
		}
		return widths;
	}

	/** Room on each side of a tab's title. */
	private static final int TAB_TEXT_PADDING = 8;

	/** Places widgets in a row ending at {@code right}, and adds them left to right. */
	private void placeRow(List<AbstractWidget> widgets, int right, int y) {
		int total = 0;
		for (AbstractWidget widget : widgets) {
			total += widget.getWidth();
		}
		total += Theme.GAP * Math.max(0, widgets.size() - 1);
		int x = right - total;
		for (AbstractWidget widget : widgets) {
			widget.setPosition(x, y);
			addRenderableWidget(widget);
			x += widget.getWidth() + Theme.GAP;
		}
	}

	// ---- Keys, closing, pausing ----

	/** How many key presses this screen has handled; a change tells a list the player switched to the keyboard. */
	public int keyPresses() {
		return keyPresses;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		keyPresses++;
		if (hasOverlay() && event.key() == Keys.ESCAPE) {
			closeOverlay();
			return true;
		}
		if (event.key() == Keys.TAB && event.hasControlDown() && !hasOverlay()) {
			selectTab(currentTab + (event.hasShiftDown() ? -1 : 1));
			return true;
		}
		// Ctrl+Z (Cmd+Z on Mac) undoes the last quick action while its toast shows; a text field keeps it for itself.
		if (event.key() == Keys.Z && event.hasControlDownWithQuirk() && !hasOverlay() && toast != null && toast.undo != null
				&& !(getFocused() instanceof net.minecraft.client.gui.components.EditBox)) {
			pressUndo();
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public void onClose() {
		if (!hasUnsavedChanges()) {
			closeNow();
			return;
		}
		minecraft.gui.setScreen(new SculptDialog(this,
				Component.translatable("soundsculptor.ui.unsaved.title"),
				Component.translatable("soundsculptor.ui.unsaved.message"),
				List.of(
						new SculptDialog.Choice(Component.translatable("soundsculptor.ui.save"), () -> {
							if (saveChanges()) {
								closeNow();
							}
						}),
						new SculptDialog.Choice(Component.translatable("soundsculptor.ui.discard"), () -> {
							discardChanges();
							closeNow();
						}),
						new SculptDialog.Choice(Component.translatable("soundsculptor.ui.keep_editing"), () -> { })),
				0, 2));
	}

	protected void closeNow() {
		minecraft.gui.setScreen(parent);
	}

	@Override
	public boolean isPauseScreen() {
		return tabs().get(currentTab).pausesGame();
	}

	// ---- Drawing ----

	// Minecraft 26.3 and older; the next method is the same for 26.4 and newer (GuiCompat).
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		drawScreen(g, mouseX, mouseY, partialTick);
	}

	public void extractRenderState(GuiGraphicsExtractor g) {
		drawScreen(g, GuiCompat.mouseX(g), GuiCompat.mouseY(g), GuiCompat.partialTick(g));
	}

	private void drawScreen(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		Tooltips.refresh(children());
		GuiCompat.draw(SUPER_EXTRACT_RENDER_STATE, this, g, mouseX, mouseY, partialTick);
	}

	/** Panels and text are part of the background so widgets draw on top of them. */
	// Minecraft 26.3 and older; the next method is the same for 26.4 and newer (GuiCompat).
	public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		drawBackground(g, mouseX, mouseY, partialTick);
	}

	public void extractBackground(GuiGraphicsExtractor g) {
		drawBackground(g, GuiCompat.mouseX(g), GuiCompat.mouseY(g), GuiCompat.partialTick(g));
	}

	/** The background: a subclass that adds to it overrides this and calls it first. */
	protected void drawBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		GuiCompat.draw(SUPER_EXTRACT_BACKGROUND, this, g, mouseX, mouseY, partialTick);
		Draw.fill(g, 0, 0, width, height, Theme.BODY);
		Draw.fill(g, 0, 0, width, HEADER_HEIGHT + tabBarHeight(), Theme.PANEL);
		Draw.fill(g, 0, HEADER_HEIGHT + tabBarHeight(), width, 1, Theme.SEPARATOR);
		Draw.fill(g, 0, height - FOOTER_HEIGHT, width, FOOTER_HEIGHT, Theme.PANEL);
		Draw.fill(g, 0, height - FOOTER_HEIGHT, width, 1, Theme.SEPARATOR);

		int textY = (HEADER_HEIGHT - font.lineHeight) / 2 + 1;
		Draw.text(g, font, title, Theme.PADDING, textY, Theme.TEXT);
		Component subtitle = headerSubtitle();
		if (subtitle != null) {
			int x = Theme.PADDING + font.width(title) + 2 * Theme.GAP;
			int headerWidgetsLeft = leftmostHeaderWidget();
			Draw.truncatedText(g, font, subtitle.getString(), x, textY, Math.max(0, headerWidgetsLeft - x - Theme.GAP), Theme.TEXT_DIM);
		}
		for (Body.Label label : labels) {
			Draw.truncatedText(g, font, label.text().get().getString(), label.x(), label.y(), label.width(), Theme.TEXT_DIM);
		}
	}

	private int leftmostHeaderWidget() {
		int left = width;
		for (var child : super.children()) {
			if (child instanceof AbstractWidget widget && widget.getBottom() <= HEADER_HEIGHT) {
				left = Math.min(left, widget.getX());
			}
		}
		return left;
	}

	/**
	 * Simple top-to-bottom layout for a tab's body. Rows are placed left to right; a text field reserves room for
	 * its error message.
	 */
	public static final class Body {
		private final int x;
		private final int top;
		private final int width;
		private final int height;
		private int cursorY;
		private final List<AbstractWidget> widgets = new ArrayList<>();
		private final List<Label> labels = new ArrayList<>();

		public record Label(Supplier<Component> text, int x, int y, int width) {
		}

		Body(int x, int top, int width, int height) {
			this.x = x;
			this.top = top;
			this.width = width;
			this.height = height;
			this.cursorY = top;
		}

		public int width() {
			return width;
		}

		public int x() {
			return x;
		}

		public int top() {
			return top;
		}

		public int bottom() {
			return top + height;
		}

		/** Pixels left between the next row and the bottom of the body; negative when the content overflows. */
		public int remaining() {
			return bottom() - cursorY;
		}

		/** Whether the content is taller than the body (a scrolling list should be used instead). */
		public boolean overflows() {
			return cursorY - Theme.GAP > bottom();
		}

		/** Adds widgets side by side on one row, left to right. Widths wider than the body are reduced. */
		public Body row(AbstractWidget... row) {
			int rowX = x;
			int rowHeight = 0;
			for (AbstractWidget widget : row) {
				if (widget.getWidth() > x + width - rowX) {
					widget.setWidth(Math.max(0, x + width - rowX));
				}
				widget.setPosition(rowX, cursorY);
				rowX += widget.getWidth() + Theme.GAP;
				rowHeight = Math.max(rowHeight, heightOf(widget));
				widgets.add(widget);
			}
			cursorY += rowHeight + Theme.GAP;
			return this;
		}

		/**
		 * Adds widgets left to right like {@link #row}, but a widget that does not fit in what is left of the line
		 * starts the next line, so a toolbar wraps instead of cutting a control's text (PRD 9.3). Widths wider than the
		 * body are reduced.
		 */
		public Body flow(AbstractWidget... row) {
			int[] widths = new int[row.length];
			for (int i = 0; i < row.length; i++) {
				if (row[i].getWidth() > width) {
					row[i].setWidth(width);
				}
				widths[i] = row[i].getWidth();
			}
			List<RowFlow.Spot> spots = RowFlow.place(widths, width, Theme.GAP);
			int line = 0;
			int lineHeight = 0;
			for (int i = 0; i < row.length; i++) {
				RowFlow.Spot spot = spots.get(i);
				if (spot.line() != line) {
					cursorY += lineHeight + Theme.GAP;
					line = spot.line();
					lineHeight = 0;
				}
				row[i].setPosition(x + spot.x(), cursorY);
				lineHeight = Math.max(lineHeight, heightOf(row[i]));
				widgets.add(row[i]);
			}
			cursorY += lineHeight + Theme.GAP;
			return this;
		}

		/** A widget's height on a row: a text field reserves room for its error message. */
		private static int heightOf(AbstractWidget widget) {
			return widget.getHeight() + (widget instanceof SculptTextField ? SculptTextField.ERROR_SLOT_HEIGHT : 0);
		}

		/** A line of text; the supplier is read every frame, so it can show live values. */
		public Body label(Supplier<Component> text) {
			labels.add(new Label(text, x, cursorY + 2, width));
			cursorY += net.minecraft.client.Minecraft.getInstance().font.lineHeight + Theme.GAP;
			return this;
		}

		/**
		 * Text that wraps onto as many lines as it needs at the body's width, pushing what follows down (PRD 9.3: a
		 * longer translation wraps instead of being cut). The supplier is read every frame, like {@link #label}; the
		 * number of lines is set by the text when the body is laid out (see {@link WrappedLines#line}).
		 */
		public Body wrappedLabel(Supplier<Component> text) {
			Font font = net.minecraft.client.Minecraft.getInstance().font;
			Wrapper wrapper = new Wrapper(font, text, width);
			int reserved = WrappedLines.count(wrapper.lines());
			for (int i = 0; i < reserved; i++) {
				int index = i;
				labels.add(new Label(() -> Component.literal(WrappedLines.line(wrapper.lines(), reserved, index)),
						x, cursorY + 2 + i * font.lineHeight, width));
			}
			cursorY += reserved * font.lineHeight + Theme.GAP;
			return this;
		}

		/** A wrapped label's text split into lines, split again only when the text changes. */
		private static final class Wrapper {
			private final Font font;
			private final Supplier<Component> text;
			private final int width;
			private String last;
			private List<String> lines;

			Wrapper(Font font, Supplier<Component> text, int width) {
				this.font = font;
				this.text = text;
				this.width = width;
			}

			List<String> lines() {
				String now = text.get().getString();
				if (!now.equals(last)) {
					List<String> split = new ArrayList<>();
					for (FormattedText line : font.getSplitter().splitLines(now, width, Style.EMPTY)) {
						split.add(GuiCompat.plain(line));
					}
					last = now;
					lines = split;
				}
				return lines;
			}
		}

		/** Adds one widget that takes the full width and all the remaining height (e.g. a list). */
		public Body fill(AbstractWidget widget) {
			widget.setPosition(x, cursorY);
			widget.setWidth(width);
			widget.setHeight(Math.max(SculptList.ROW_HEIGHT, bottom() - cursorY));
			widgets.add(widget);
			cursorY += widget.getHeight() + Theme.GAP;
			return this;
		}

		public Body space(int pixels) {
			cursorY += pixels;
			return this;
		}

		public List<AbstractWidget> widgets() {
			return widgets;
		}

		public List<Label> labels() {
			return labels;
		}
	}
}
