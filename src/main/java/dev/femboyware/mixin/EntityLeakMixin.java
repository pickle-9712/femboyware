package dev.femboyware.mixin;

import dev.femboyware.util.EntityLeakTracker;
import dev.femboyware.util.HiddenLight;
import dev.femboyware.util.playerbypass.V;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityLinkPacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Activity Finder: shows its tracker packets on the main thread just before the game applies them. Sends nothing. */
@Mixin(ClientPacketListener.class)
public abstract class EntityLeakMixin {
	private static final String MAIN = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/network/PacketProcessor;)V";

	@Inject(method = "handleLogin", at = @At(value = "INVOKE", target = MAIN, shift = At.Shift.AFTER))
	private void femboyware$leakLogin(ClientboundLoginPacket packet, CallbackInfo ci) {
		EntityLeakTracker.reset();
	}

	@Inject(method = "handleRespawn", at = @At(value = "INVOKE", target = MAIN, shift = At.Shift.AFTER))
	private void femboyware$leakRespawn(ClientboundRespawnPacket packet, CallbackInfo ci) {
		EntityLeakTracker.reset();
	}

	@Inject(method = "handleLevelChunkWithLight", at = @At(value = "INVOKE", target = MAIN, shift = At.Shift.AFTER))
	private void femboyware$leakChunk(ClientboundLevelChunkWithLightPacket packet, CallbackInfo ci) {
		HiddenLight.onChunk(V.x(packet), V.z(packet));
	}

	@Inject(method = "handleLightUpdatePacket", at = @At(value = "INVOKE", target = MAIN, shift = At.Shift.AFTER))
	private void femboyware$leakLight(ClientboundLightUpdatePacket packet, CallbackInfo ci) {
		HiddenLight.onChunk(V.x(packet), V.z(packet));
	}

	@Inject(method = "handleAddEntity", at = @At(value = "INVOKE", target = MAIN, shift = At.Shift.AFTER))
	private void femboyware$leakAdd(ClientboundAddEntityPacket packet, CallbackInfo ci) {
		EntityLeakTracker.onAdd(packet);
	}

	@Inject(method = "handleRemoveEntities", at = @At(value = "INVOKE", target = MAIN, shift = At.Shift.AFTER))
	private void femboyware$leakRemove(ClientboundRemoveEntitiesPacket packet, CallbackInfo ci) {
		//? if >=26.3 {
		/*EntityLeakTracker.onRemove(packet.entityIds());
		*///?} else {
		EntityLeakTracker.onRemove(packet.getEntityIds());
		//?}
	}

	@Inject(method = "handleEntityPositionSync", at = @At(value = "INVOKE", target = MAIN, shift = At.Shift.AFTER))
	private void femboyware$leakSync(ClientboundEntityPositionSyncPacket packet, CallbackInfo ci) {
		EntityLeakTracker.onPosition(packet.id(), V.syncPosition(packet));
	}

	@Inject(method = "handleTeleportEntity", at = @At(value = "INVOKE", target = MAIN, shift = At.Shift.AFTER))
	private void femboyware$leakTeleport(ClientboundTeleportEntityPacket packet, CallbackInfo ci) {
		// Relative ones say how far, not where
		if (packet.relatives().isEmpty()) EntityLeakTracker.onPosition(packet.id(), packet.change().position());
	}

	@Inject(method = "handleSetEntityPassengersPacket", at = @At(value = "INVOKE", target = MAIN, shift = At.Shift.AFTER))
	private void femboyware$leakPassengers(ClientboundSetPassengersPacket packet, CallbackInfo ci) {
		EntityLeakTracker.onPassengers(packet);
	}

	@Inject(method = "handleEntityLinkPacket", at = @At(value = "INVOKE", target = MAIN, shift = At.Shift.AFTER))
	private void femboyware$leakLink(ClientboundSetEntityLinkPacket packet, CallbackInfo ci) {
		EntityLeakTracker.onLink(packet);
	}

	@Inject(method = "handleDamageEvent", at = @At(value = "INVOKE", target = MAIN, shift = At.Shift.AFTER))
	private void femboyware$leakDamage(ClientboundDamageEventPacket packet, CallbackInfo ci) {
		EntityLeakTracker.onDamage(packet);
	}

	@Inject(method = "handleTakeItemEntity", at = @At(value = "INVOKE", target = MAIN, shift = At.Shift.AFTER))
	private void femboyware$leakPickup(ClientboundTakeItemEntityPacket packet, CallbackInfo ci) {
		EntityLeakTracker.onPickup(packet);
	}

	@Inject(method = "handleBlockDestruction", at = @At(value = "INVOKE", target = MAIN, shift = At.Shift.AFTER))
	private void femboyware$leakMining(ClientboundBlockDestructionPacket packet, CallbackInfo ci) {
		EntityLeakTracker.onMining(packet);
	}

	@Inject(method = "handleSoundEvent", at = @At(value = "INVOKE", target = MAIN, shift = At.Shift.AFTER))
	private void femboyware$leakSound(ClientboundSoundPacket packet, CallbackInfo ci) {
		EntityLeakTracker.onSound(packet);
	}
}
