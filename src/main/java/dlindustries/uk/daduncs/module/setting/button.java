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

public final class button extends Setting<button> {
	private final Runnable action;
	private final String idleLabel;
	private String feedbackLabel;
	private long feedbackUntilMs;

	public button(CharSequence name, Runnable action) {
		this(name, "Click", action);
	}

	public button(CharSequence name, String idleLabel, Runnable action) {
		super(name);
		this.idleLabel = idleLabel == null || idleLabel.isEmpty() ? "Click" : idleLabel;
		this.action = action;
	}

	public void trigger() {
		if (action != null) {
			action.run();
		}
	}

	public void showFeedback(String label, long durationMs) {
		this.feedbackLabel = label;
		this.feedbackUntilMs = java.lang.System.currentTimeMillis() + Math.max(0L, durationMs);
	}

	public boolean isShowingFeedback() {
		return feedbackLabel != null && java.lang.System.currentTimeMillis() < feedbackUntilMs;
	}

	public String getButtonLabel() {
		return isShowingFeedback() ? feedbackLabel : idleLabel;
	}
}
