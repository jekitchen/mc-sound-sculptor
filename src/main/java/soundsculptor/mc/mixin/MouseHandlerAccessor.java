package soundsculptor.mc.mixin;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The pointer's position in window pixels, as the game last saw it. {@code MouseHandler.xpos()} and {@code ypos()}
 * read these fields until 26.3; 26.4 removed the methods and kept the fields.
 */
@Mixin(MouseHandler.class)
public interface MouseHandlerAccessor {
	@Accessor("xpos")
	double soundsculptor$xpos();

	@Accessor("ypos")
	double soundsculptor$ypos();
}
