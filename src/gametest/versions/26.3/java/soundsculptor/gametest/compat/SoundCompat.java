package soundsculptor.gametest.compat;

import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;

/**
 * Minecraft 26.3 version of the sound helpers. Keep the public API identical in every version's copy.
 * 26.3 has {@code forUI(Holder, pitch)}; its volume is 0.25.
 */
public final class SoundCompat {
	private SoundCompat() {
	}

	/** A menu sound such as a button click: no position, at pitch 1. */
	public static SimpleSoundInstance ui(Holder<SoundEvent> sound) {
		return SimpleSoundInstance.forUI(sound, 1.0F);
	}

	/** {@link #ui(Holder)} for a sound event that is not registered. */
	public static SimpleSoundInstance ui(SoundEvent sound) {
		return ui(Holder.direct(sound));
	}
}
