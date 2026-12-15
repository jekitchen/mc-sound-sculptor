package soundsculptor.mc.mixin;

import java.util.List;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * What a screen draws, in order, so a Sound Sculptor screen can add something that is drawn but never focused or
 * clicked (a pop-up's panel, the toast and pop-up layer). {@code Screen.addRenderableOnly} did this until 26.3; 26.4
 * removed it, and the list it added to is the same in both.
 */
@Mixin(Screen.class)
public interface ScreenAccessor {
	@Accessor("renderables")
	List<Renderable> soundsculptor$renderables();
}
