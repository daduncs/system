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

package dlindustries.uk.daduncs.utils.rotation;

import dlindustries.uk.daduncs.System;
import dlindustries.uk.daduncs.event.EventManager;
import dlindustries.uk.daduncs.event.events.*;
import dlindustries.uk.daduncs.utils.RotationUtils;

import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.network.packet.s2c.play.PositionFlag;
import net.minecraft.util.math.MathHelper;

import static dlindustries.uk.daduncs.System.mc;

public final class RotatorManager implements PacketSendListener, BlockBreakingListener, ItemUseListener, AttackListener, MovementPacketListener, PacketReceiveListener {
	private boolean enabled;
	private boolean rotateBack;
	private boolean resetRotation;
	private final EventManager eventManager = System.INSTANCE.eventManager;
	private Rotation currentRotation;
	private float clientYaw, clientPitch;
	private volatile float serverYaw, serverPitch;

	public RotatorManager() {
		eventManager.add(PacketSendListener.class, this);
		eventManager.add(AttackListener.class, this);
		eventManager.add(ItemUseListener.class, this);
		eventManager.add(MovementPacketListener.class, this);
		eventManager.add(PacketReceiveListener.class, this);
		eventManager.add(BlockBreakingListener.class, this);

		enabled = true;
		rotateBack = false;
		resetRotation = false;

		this.serverYaw = 0;
		this.serverPitch = 0;

		this.clientYaw = 0;
		this.clientPitch = 0;
	}

	public void shutDown() {
		eventManager.remove(PacketSendListener.class, this);
		eventManager.remove(AttackListener.class, this);
		eventManager.remove(ItemUseListener.class, this);
		eventManager.remove(MovementPacketListener.class, this);
		eventManager.remove(PacketReceiveListener.class, this);
		eventManager.remove(BlockBreakingListener.class, this);
	}

	public Rotation getServerRotation() {
		return new Rotation(serverYaw, serverPitch);
	}

	public void enable() {
		enabled = true;
		rotateBack = false;
	}

	public boolean isEnabled() {
		return enabled;
	}

	public void disable() {
		if (isEnabled()) {
			enabled = false;
			if (!rotateBack) rotateBack = true;
		}
	}

	public void setRotation(Rotation rotation) {
		currentRotation = rotation;
	}

	public void setRotation(double yaw, double pitch) {
		setRotation(new Rotation(yaw, pitch));
	}

	private void resetClientRotation() {
		if (mc != null && mc.player != null) {
			mc.player.setYaw(clientYaw);
			mc.player.setPitch(MathHelper.clamp(clientPitch, -90.0f, 90.0f));
		}

		resetRotation = false;
	}

	public void setClientRotation(Rotation rotation) {
		if (mc == null || mc.player == null || rotation == null) return;
		this.clientYaw = mc.player.getYaw();
		this.clientPitch = mc.player.getPitch();

		mc.player.setYaw((float) rotation.yaw());
		mc.player.setPitch(MathHelper.clamp((float) rotation.pitch(), -90.0f, 90.0f));

		resetRotation = true;
	}

	public void setServerRotation(Rotation rotation) {
		if (rotation == null) return;
		this.serverYaw = (float) rotation.yaw();
		this.serverPitch = MathHelper.clamp((float) rotation.pitch(), -90.0f, 90.0f);
	}

	private boolean wasDisabled;

	@Override
	public void onAttack(AttackEvent event) {
		if (!isEnabled() && wasDisabled) {
			enabled = true;
			wasDisabled = false;
		}
	}

	@Override
	public void onItemUse(ItemUseEvent event) {
		if (!event.isCancelled() && isEnabled()) {
			enabled = false;
			wasDisabled = true;
		}
	}

	@Override
	public void onPacketSend(PacketSendEvent event) {
		if (event.packet instanceof PlayerMoveC2SPacket packet) {
			if (packet.changesLook()) {
				serverYaw = packet.getYaw(serverYaw);
				serverPitch = MathHelper.clamp(packet.getPitch(serverPitch), -90.0f, 90.0f);
			}
			if (resetRotation && mc != null && mc.isOnThread() && mc.player != null) {
				resetClientRotation();
			}
		}
	}

	@Override
	public void onBlockBreaking(BlockBreakingEvent event) {
		if (!event.isCancelled() && isEnabled()) {
			enabled = false;
			wasDisabled = true;
		}
	}

	@Override
	public void onSendMovementPackets() {
		if (mc == null || mc.player == null) return;
		if (resetRotation) {
			resetClientRotation();
		}
		if (isEnabled() && currentRotation != null) {
			setClientRotation(currentRotation);
			setServerRotation(currentRotation);

			return;
		}

		if (rotateBack) {
			Rotation serverRot = new Rotation(serverYaw, serverPitch);
			Rotation clientRot = new Rotation(mc.player.getYaw(), mc.player.getPitch());
			double gcd = Math.max(1e-4, RotationUtils.getGCD());

			if (Math.abs(MathHelper.wrapDegrees((float) (clientRot.yaw() - serverRot.yaw()))) > gcd * 0.5
					|| Math.abs(clientRot.pitch() - serverRot.pitch()) > gcd * 0.5) {
				Rotation smoothRotation = RotationUtils.getSmoothRotation(serverRot, clientRot, 0.2);
				smoothRotation = RotationUtils.applyGCD(serverYaw, serverPitch, (float) smoothRotation.yaw(), (float) smoothRotation.pitch(), null, false);

				setClientRotation(smoothRotation);
				setServerRotation(smoothRotation);
			} else {
				rotateBack = false;
			}
		}
	}

	@Override
	public void onPacketReceive(PacketReceiveEvent event) {
		if (event.packet instanceof PlayerPositionLookS2CPacket packet) {
			var relatives = packet.relatives();
			float newYaw = relatives.contains(PositionFlag.Y_ROT) ? serverYaw + packet.change().yaw() : packet.change().yaw();
			float newPitch = relatives.contains(PositionFlag.X_ROT) ? serverPitch + packet.change().pitch() : packet.change().pitch();
			if (Float.isFinite(newYaw)) serverYaw = newYaw;
			if (Float.isFinite(newPitch)) serverPitch = MathHelper.clamp(newPitch, -90.0f, 90.0f);
		}
	}
}
