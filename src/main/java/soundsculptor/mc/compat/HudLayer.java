package soundsculptor.mc.compat;

import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * A HUD element in both forms of Fabric's {@link HudElement}, so one jar registers it on every supported version
 * (docs/PORTING.md, "One jar for every version"): {@code extractRenderState(GuiGraphicsExtractor, DeltaTracker)} up
 * to 26.3, {@code extractRenderState(GuiGraphicsExtractor)} from 26.4. Sound Sculptor's HUD elements do not use the
 * delta.
 */
public final class HudLayer implements HudElement {
	private final Consumer<GuiGraphicsExtractor> draw;

	public HudLayer(Consumer<GuiGraphicsExtractor> draw) {
		this.draw = draw;
	}

	// Minecraft 26.3 and older; the next method is the same for 26.4 and newer.
	public void extractRenderState(GuiGraphicsExtractor g, DeltaTracker delta) {
		draw.accept(g);
	}

	public void extractRenderState(GuiGraphicsExtractor g) {
		draw.accept(g);
	}
}
