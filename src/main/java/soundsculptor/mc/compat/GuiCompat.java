package soundsculptor.mc.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.FormattedText;

/**
 * Bridges the two shapes of Minecraft's GUI drawing API, so one jar draws on every supported version
 * (docs/PORTING.md, "One jar for every version").
 *
 * <p>Up to 26.3 every drawing method takes the pointer position and the partial tick as arguments
 * ({@code extractWidgetRenderState(GuiGraphicsExtractor, int, int, float)}). From 26.4 it takes only the
 * {@link GuiGraphicsExtractor}, which carries them ({@code mouseX()}, {@code mouseY()}, {@code partialTicks()}). A
 * Sound Sculptor class that overrides such a method declares both forms, without {@code @Override} (each version sees
 * only one of them as an override), and both call one shared method:
 *
 * <pre>
 * // 26.3 and older
 * protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
 *     draw(g, mouseX, mouseY, partialTick);
 * }
 *
 * // 26.4 and newer
 * protected void extractContents(GuiGraphicsExtractor g) {
 *     draw(g, GuiCompat.mouseX(g), GuiCompat.mouseY(g), GuiCompat.partialTick(g));
 * }
 * </pre>
 *
 * A call to the superclass's version or to another widget's goes through a {@link MethodHandle} from
 * {@link #superDraw} or {@link #extractWidget}, found once when the class loads.
 */
public final class GuiCompat {
	/** {@code (Object, GuiGraphicsExtractor, int, int, float) -> void}: every drawing call, whichever form the game has. */
	public static final MethodType DRAW = MethodType.methodType(void.class, Object.class, GuiGraphicsExtractor.class, int.class,
			int.class, float.class);

	private static final MethodType WITH_POINTER = MethodType.methodType(void.class, GuiGraphicsExtractor.class, int.class, int.class,
			float.class);
	private static final MethodType WITHOUT_POINTER = MethodType.methodType(void.class, GuiGraphicsExtractor.class);

	/** {@code GuiGraphicsExtractor.mouseX()} and the others, from 26.4; {@code null} before. */
	private static final MethodHandle MOUSE_X = RuntimeLookup.virtualMethodOrNull(GuiGraphicsExtractor.class, "mouseX",
			MethodType.methodType(int.class));
	private static final MethodHandle MOUSE_Y = RuntimeLookup.virtualMethodOrNull(GuiGraphicsExtractor.class, "mouseY",
			MethodType.methodType(int.class));
	private static final MethodHandle PARTIAL_TICKS = RuntimeLookup.virtualMethodOrNull(GuiGraphicsExtractor.class, "partialTicks",
			MethodType.methodType(float.class));
	/** {@code AbstractWidget.extractRenderState} as {@link #DRAW}. */
	private static final MethodHandle EXTRACT_WIDGET = adapt(drawMethod(MethodHandles.publicLookup(), AbstractWidget.class,
			"extractRenderState", null));
	/**
	 * {@code FormattedText.getString()} up to 26.3; from 26.4 {@code getString(FormattedText.DEFAULT_MAX_ITERATION)}, as
	 * {@code (FormattedText) -> String}.
	 */
	private static final MethodHandle PLAIN_STRING = plainString();

	private GuiCompat() {
	}

	/** Whether this game passes the pointer position in the {@link GuiGraphicsExtractor} (26.4 and newer). */
	public static boolean pointerInGraphics() {
		return MOUSE_X != null;
	}

	/** The pointer's x position the game draws this frame with (26.4 and newer only). */
	public static int mouseX(GuiGraphicsExtractor g) {
		try {
			return (int) MOUSE_X.invokeExact(g);
		} catch (Throwable t) {
			throw rethrow(t);
		}
	}

	/** The pointer's y position the game draws this frame with (26.4 and newer only). */
	public static int mouseY(GuiGraphicsExtractor g) {
		try {
			return (int) MOUSE_Y.invokeExact(g);
		} catch (Throwable t) {
			throw rethrow(t);
		}
	}

	/** The partial tick the game draws this frame with (26.4 and newer only). */
	public static float partialTick(GuiGraphicsExtractor g) {
		try {
			return (float) PARTIAL_TICKS.invokeExact(g);
		} catch (Throwable t) {
			throw rethrow(t);
		}
	}

	/** Draws {@code widget} ({@code AbstractWidget.extractRenderState}), in whichever form the game has. */
	public static void extractWidget(AbstractWidget widget, GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		draw(EXTRACT_WIDGET, widget, g, mouseX, mouseY, partialTick);
	}

	/**
	 * The superclass's drawing method {@code owner.name}, as {@link #DRAW}, for a {@code super} call from
	 * {@code caller}'s class. Pass {@code MethodHandles.lookup()} from that class.
	 */
	public static MethodHandle superDraw(MethodHandles.Lookup caller, Class<?> owner, String name) {
		return adapt(drawMethod(caller, owner, name, caller.lookupClass()));
	}

	/** Calls a handle from {@link #superDraw}. */
	public static void draw(MethodHandle handle, Object self, GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		try {
			handle.invokeExact(self, g, mouseX, mouseY, partialTick);
		} catch (Throwable t) {
			throw rethrow(t);
		}
	}

	/** The text of {@code text} without its styles. */
	public static String plain(FormattedText text) {
		try {
			return (String) PLAIN_STRING.invokeExact(text);
		} catch (Throwable t) {
			throw rethrow(t);
		}
	}

	/**
	 * {@code owner.name(GuiGraphicsExtractor)} (26.4 and newer) or {@code owner.name(GuiGraphicsExtractor, int, int,
	 * float)}: virtual, or a {@code super} call from {@code specialCaller} when that is not {@code null}.
	 */
	private static MethodHandle drawMethod(MethodHandles.Lookup lookup, Class<?> owner, String name, Class<?> specialCaller) {
		// The form follows the game, not what the class declares: a Sound Sculptor class declares both.
		MethodType type = pointerInGraphics() ? WITHOUT_POINTER : WITH_POINTER;
		try {
			return specialCaller == null ? lookup.findVirtual(owner, name, type) : lookup.findSpecial(owner, name, type, specialCaller);
		} catch (NoSuchMethodException | IllegalAccessException e) {
			throw new IllegalStateException(owner.getName() + " has no drawing method " + name + type
					+ ": this Minecraft version is not supported", e);
		}
	}

	/** Turns either form into {@link #DRAW}: the one without the pointer ignores the last three arguments. */
	private static MethodHandle adapt(MethodHandle handle) {
		if (handle.type().parameterCount() == 2) {
			handle = MethodHandles.dropArguments(handle, 2, int.class, int.class, float.class);
		}
		return handle.asType(DRAW);
	}

	private static MethodHandle plainString() {
		MethodHandle withoutLimit = RuntimeLookup.virtualMethodOrNull(FormattedText.class, "getString", MethodType.methodType(String.class));
		if (withoutLimit != null) {
			return withoutLimit;
		}
		MethodHandle withLimit = RuntimeLookup.virtualMethod(FormattedText.class, "getString",
				MethodType.methodType(String.class, int.class));
		return MethodHandles.insertArguments(withLimit, 1, RuntimeLookup.staticInt(FormattedText.class, "DEFAULT_MAX_ITERATION"));
	}

	private static RuntimeException rethrow(Throwable t) {
		if (t instanceof RuntimeException e) {
			return e;
		}
		if (t instanceof Error e) {
			throw e;
		}
		return new IllegalStateException(t);
	}
}
