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

import java.util.function.Consumer;

public final class bool extends Setting<bool> {
	private boolean value;
	private final boolean originalValue;
	private Consumer<Boolean> onChange;

	public bool(CharSequence name, boolean value) {
		super(name);
		this.value = value;
		this.originalValue = value;
	}

	public bool setOnChange(Consumer<Boolean> onChange) {
		this.onChange = onChange;
		return this;
	}

	public void toggle() {
		setValue(!value);
	}

	public void setValue(boolean value) {
		boolean changed = this.value != value;
		this.value = value;
		if (changed && onChange != null) {
			onChange.accept(value);
		}
	}

	public boolean getOriginalValue() {
		return originalValue;
	}

	public boolean getValue() {
		return value;
	}
}
