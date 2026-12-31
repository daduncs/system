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

package dlindustries.uk.daduncs.module.setting;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

public final class mode<T extends Enum<T>> extends Setting<mode<T>> {
	public int index;
	private final List<T> possibleValues;
	private final int originalValue;
	private final Map<T, String> modeLabels;
	private final Map<T, CharSequence> modeTags;
	private final Map<T, CharSequence> modeDescriptions;

	public mode(CharSequence name, T defaultValue, Class<T> type) {
		super(name);
		T[] values = type.getEnumConstants();
		this.possibleValues = Arrays.asList(values);
		int idx = this.possibleValues.indexOf(defaultValue);
		this.index = idx >= 0 ? idx : 0;
		this.originalValue = this.index;
		this.modeLabels = new EnumMap<>(type);
		this.modeTags = new EnumMap<>(type);
		this.modeDescriptions = new EnumMap<>(type);
	}

	public mode<T> setModeLabel(T mode, String label) {
		modeLabels.put(mode, label);
		return this;
	}

	public String getModeLabel() {
		return getModeLabel(index);
	}

	public String getModeLabel(int option) {
		T selected = possibleValues.get(option);
		return modeLabels.getOrDefault(selected, selected.name().replace('_', ' '));
	}

	public mode<T> setModeTag(T mode, CharSequence tag) {
		if (mode != null) {
			if (tag == null) modeTags.remove(mode);
			else modeTags.put(mode, tag);
		}
		return this;
	}

	public mode<T> setModeDescription(T mode, CharSequence description) {
		if (mode != null) {
			if (description == null) modeDescriptions.remove(mode);
			else modeDescriptions.put(mode, description);
		}
		return this;
	}

	@Override
	public CharSequence getTag() {
		CharSequence modeTag = modeTags.get(getMode());
		return modeTag != null ? modeTag : super.getTag();
	}

	@Override
	public CharSequence getDescription() {
		CharSequence modeDescription = modeDescriptions.get(getMode());
		return modeDescription != null ? modeDescription : super.getDescription();
	}

	public T getMode() {
		return possibleValues.get(index);
	}

	public void setMode(T mode) {
		int idx = possibleValues.indexOf(mode);
		if (idx >= 0)
			index = idx;
	}

	public void setModeIndex(int mode) {
		if (mode >= 0 && mode < possibleValues.size())
			index = mode;
	}

	public int getModeIndex() {
		return index;
	}

	public int getOriginalValue() {
		return originalValue;
	}

	public void cycle() {
		if (index < possibleValues.size() - 1)
			index++;
		else index = 0;
	}

	public boolean isMode(T mode) {
		return mode != null && index == possibleValues.indexOf(mode);
	}
}
