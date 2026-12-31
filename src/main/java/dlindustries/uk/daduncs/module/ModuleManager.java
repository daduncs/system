/*
 * This file is part of System Client (https://github.com/daduncs/system)
 * Website: https://download.daduncs.cloud/
 *
 * Copyright (c) 2024 - 2026 DLindustries and project contributors.
 *
 * System Client is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * System Client is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with System Client. If not, see <https://www.gnu.org/licenses/>.
 */

package dlindustries.uk.daduncs.module;

import dlindustries.uk.daduncs.System;
import dlindustries.uk.daduncs.event.events.ButtonListener;
import dlindustries.uk.daduncs.mixin.RecipeBookWidgetAccessor;
import dlindustries.uk.daduncs.module.modules.client.ClickGUI;
import dlindustries.uk.daduncs.module.modules.client.Configs;
import dlindustries.uk.daduncs.module.modules.client.Friends;
import dlindustries.uk.daduncs.module.modules.cart.*;
import dlindustries.uk.daduncs.module.modules.crystal.*;
import dlindustries.uk.daduncs.module.modules.mace.*;
import dlindustries.uk.daduncs.module.modules.spear.*;
import dlindustries.uk.daduncs.module.modules.sword.*;
import dlindustries.uk.daduncs.module.modules.misc.*;
import dlindustries.uk.daduncs.module.modules.render.*;
import dlindustries.uk.daduncs.module.setting.Setting;
import dlindustries.uk.daduncs.module.setting.bind;
import dlindustries.uk.daduncs.utils.EncryptedString;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.ingame.AbstractSignEditScreen;
import net.minecraft.client.gui.screen.ingame.BookEditScreen;
import net.minecraft.client.gui.screen.option.KeybindsScreen;
import net.minecraft.client.gui.screen.recipebook.RecipeBookWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;

import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class ModuleManager implements ButtonListener {
	private final List<Module> modules = new ArrayList<>();
	private final List<Module> coordinatedModules = new ArrayList<>();
	private final Map<Module, Integer> heldShortcuts = new HashMap<>();

	public ModuleManager() {
		addModules();
		addKeybinds();
	}

	public void addModules() {
		addWithNativeInput(new ClickGUI());
		addWithNativeInput(new Friends());
		addWithNativeInput(new Configs());

		add(new AnchorMacro());
		add(new AutoCrystal());
		add(new AutoDoubleHand());
		add(new AutoInventoryTotem());
		add(new AutoOffhandTotem());
		add(new AutoRegear());
		add(new DHand());
		add(new DoubleAnchor());
		add(new DtapSetup());
		add(new HoverTotem());
		add(new LedgeDashPrepare());
		add(new UtilitySwapper());
		add(new HitManager());

		add(new AutoPearlPull());
		add(new AutoXP());
		addWithNativeInput(new CrystalOptimizer());
		add(new ElytraSwap());
		addWithNativeInput(new FastPlace());
		add(new AutoBridge());
		add(new FireworkMacro());
		add(new KeyPearl());
		addWithNativeInput(new AntiMiss());
		addWithNativeInput(new Prevent());
		addWithNativeInput(new NameHider());
		addWithNativeInput(new Fly());
		addWithNativeInput(new NoDamage());
		addWithNativeInput(new AutoReconnect());

		addWithNativeInput(new Freecam());
		addWithNativeInput(new ModuleHud());
		addWithNativeInput(new EffectsHud());
		addWithNativeInput(new DrainHud());
		addWithNativeInput(new HotkeysHud());
		addWithNativeInput(new InventoryHud());
		addWithNativeInput(new NoBounce());
		addWithNativeInput(new PlayerESP());
		addWithNativeInput(new Esp());
		addWithNativeInput(new HandShaders());
		addWithNativeInput(new CustomSky());
		addWithNativeInput(new StorageEsp());
		addWithNativeInput(new TargetHud());
		addWithNativeInput(new Watermark());
		addWithNativeInput(new MusicHud());
		addWithNativeInput(new WorldLyrics());
		addWithNativeInput(new HitFx());
		addWithNativeInput(new Nametags());
		addWithNativeInput(new PopFx());

		add(new MaceSwap());
		add(new Grappler());

		add(new InvCart());

		add(new SpearLunge());
		addWithNativeInput(new SpearAimAssist());

		addWithNativeInput(new AimAssist());
		addWithNativeInput(new AutoJumpReset());
		addWithNativeInput(new AutoWTap());
		add(new SilentHitbox());
		addWithNativeInput(new Sprint());
		add(new TriggerBot());
		add(new MarlowTBot());
	}

	public List<Module> getEnabledModules() {
		return modules.stream()
				.filter(Module::isEnabled)
				.toList();
	}

	public boolean hasGameplayModulesEnabled() {
		for (Module module : coordinatedModules) {
			if (module.isEnabled()) return true;
		}
		return false;
	}

	public void onPlayerChanged() {
		heldShortcuts.clear();
		for (Module module : modules) {
			module.onPlayerChanged();
		}
	}

	public List<Module> getModules() {
		return Collections.unmodifiableList(modules);
	}

	public void addKeybinds() {
		System.INSTANCE.getEventManager().add(ButtonListener.class, this);

		for (Module module : modules)
			module.addSetting(new bind(EncryptedString.of("Keybind"), module.getKey(), true).setDescription(EncryptedString.of("Key to enabled the module")));
	}

	public List<Module> getModulesInCategory(Category category) {
		return modules.stream()
				.filter(module -> module.getCategory() == category
						|| category == Category.CRYSTAL && module instanceof DrainHud)
				.toList();
	}

	@SuppressWarnings("unchecked")
	public <T extends Module> T getModule(Class<T> moduleClass) {
		return (T) modules.stream()
				.filter(moduleClass::isInstance)
				.findFirst()
				.orElse(null);
	}

	public void add(Module module) {
		modules.add(module);
		coordinatedModules.add(module);
	}

	public void addWithNativeInput(Module module) {
		modules.add(module);
	}

	@Override
	public void onButtonPress(ButtonEvent event) {
		if (event.button >= 179 && event.button <= 183 ||
				event.button == GLFW.GLFW_KEY_UNKNOWN) {
			return;
		}

		boolean pressed = event.action != GLFW.GLFW_RELEASE;
		MinecraftClient mc = MinecraftClient.getInstance();
		if (mc == null || (pressed && (mc.world == null || mc.player == null || mc.currentScreen instanceof TitleScreen
				|| !mc.isWindowFocused() || mc.getOverlay() != null))) {
			return;
		}

		// Capture the screen before a GUI shortcut can close it. Never swallow hold releases.
		Screen screen = mc.currentScreen;
		boolean editing = pressed && capturesShortcut(screen);
		modules.forEach(module -> {
			// A binding can change in the editor while the original key is down.
			// Its release still ends that hold, unless a new press took it over.
			if (!pressed) {
				Integer owner = heldShortcuts.get(module);
				if (owner != null) {
					if (owner == event.button) {
						heldShortcuts.remove(module);
						if (module.isEnabled()) module.setEnabled(false);
					}
					return;
				}
			}
			if (module.getKey() != event.button)
				return;
			if (editing && !(module instanceof ClickGUI && ClickGUI.ours(screen)))
				return;

			if (hold(module)) {
				// Repeat only a hold that started in gameplay. Closing a text
				// editor while typing must not activate a shortcut.
				if (event.action == GLFW.GLFW_PRESS) heldShortcuts.put(module, event.button);
				else if (pressed && heldShortcuts.getOrDefault(module, GLFW.GLFW_KEY_UNKNOWN) != event.button) return;
				if (module.isEnabled() != pressed) module.setEnabled(pressed);
			} else if (event.action == GLFW.GLFW_PRESS) {
				heldShortcuts.remove(module);
				module.toggle();
			}
		});
	}

	private static boolean capturesShortcut(Screen screen) {
		if (screen == null) return false;
		if (ClickGUI.ours(screen) || screen instanceof ChatScreen || screen instanceof KeybindsScreen
				|| screen instanceof AbstractSignEditScreen || screen instanceof BookEditScreen) return true;
		// Creative and recipe search can focus a text field without changing the parent focus.
		for (var child : screen.children()) {
			if (child instanceof TextFieldWidget field && field.isActive()) return true;
			if (child instanceof RecipeBookWidget<?> book && book.isOpen()) {
				TextFieldWidget search = ((RecipeBookWidgetAccessor) book).system$getSearchField();
				if (search != null && search.isActive()) return true;
			}
		}
		return false;
	}

	private static boolean hold(Module module) {
		for (Setting<?> setting : module.getSettings())
			if (setting instanceof bind value && value.isModuleKey())
				return value.isHold();

		return false;
	}
}
