package dev.femboyware.module.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.femboyware.event.Render3DEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * The Italian brainrot characters for Player Model, drawn in place of the player like Tung Sahur:
 * Tralalero Tralala (the shark in blue sneakers), Bombardiro Crocodilo (the crocodile bomber),
 * Ballerina Cappuccina (the cappuccino cup ballerina) and Chimpanzini Bananini (the monkey in a banana).
 * <p>
 * Each is built once into meshes, one per moving part, in model space: facing +Z, feet at y 0,
 * about {@code height} tall. Each frame the parts are posed (legs walking, tail swinging, wings
 * spreading, peel opening) and replayed.
 */
final class BrainrotModels {
	private BrainrotModels() {
	}

	private static final Vec3 LIGHT = new Vec3(0.35, 0.75, 0.55).normalize();

	// ---------------------------------------------------------------- per player animation

	/** What eases over time for one player: wing spread, peel opening, ballerina spin. */
	private static final class Anim {
		float wings, peel, spin, spinSpeed;
		long last = System.nanoTime();
	}

	private static final Map<Integer, Anim> ANIMS = new HashMap<>();

	private static Anim anim(Player player) {
		if (ANIMS.size() > 64) ANIMS.clear();
		return ANIMS.computeIfAbsent(player.getId(), id -> new Anim());
	}

	private static float approach(float value, float target, float step) {
		return value < target ? Math.min(target, value + step) : Math.max(target, value - step);
	}

	// ---------------------------------------------------------------- drawing

	/** Draws {@code shape} for {@code player} with their feet at {@code at} (camera relative). */
	static void draw(PlayerModelModule.Shape shape, Render3DEvent event, Player player, Vec3 at, float yaw, float tickDelta) {
		if (shark == null) build();
		Anim anim = anim(player);
		long now = System.nanoTime();
		float dt = Math.min(0.1f, (now - anim.last) / 1e9f);
		anim.last = now;

		float walk = Math.min(1, player.walkAnimation.speed(tickDelta));
		float walkPos = player.walkAnimation.position(tickDelta);
		float swing = player.getAttackAnim(tickDelta);
		float age = player.tickCount + tickDelta;

		PoseStack matrices = event.matrices();
		VertexConsumer quads = event.consumers().getBuffer(RenderTypes.debugQuads());
		matrices.pushPose();
		matrices.translate(at.x, at.y, at.z);
		matrices.mulPose(Axis.YP.rotation(yaw));
		switch (shape) {
			case TRALALERO_TRALALA -> tralalero(matrices, quads, player, walk, walkPos, swing, age);
			case BOMBARDIRO_CROCODILO -> bombardiro(matrices, quads, player, anim, dt, walk, walkPos, age, tickDelta);
			case BALLERINA_CAPPUCCINA -> ballerina(matrices, quads, player, anim, dt, walk, walkPos, age);
			case CHIMPANZINI_BANANINI -> chimpanzini(matrices, quads, player, anim, dt, walk, walkPos, swing);
			default -> {
			}
		}
		matrices.popPose();
	}

	private static void scaleTo(PoseStack matrices, Player player, float height) {
		float size = player.getBbHeight() / height * 1.05f;
		matrices.scale(size, size, size);
	}

	/** Draws {@code mesh} at {@code pivot}, turned {@code xDeg} about X (legs and arms swinging). */
	private static void limb(PoseStack matrices, VertexConsumer quads, Mesh mesh, double x, double y, double z, float xDeg, boolean mirror) {
		matrices.pushPose();
		matrices.translate(x, y, z);
		if (mirror) matrices.scale(-1, 1, 1);
		matrices.mulPose(Axis.XP.rotationDegrees(xDeg));
		mesh.draw(quads, matrices.last());
		matrices.popPose();
	}

	private static float stride(float walkPos, float walk, float phase, float degrees) {
		return (float) Math.sin(walkPos * 0.6662f + phase) * degrees * walk;
	}

	// ---- Tralalero Tralala

	private static void tralalero(PoseStack matrices, VertexConsumer quads, Player player, float walk, float walkPos, float swing, float age) {
		scaleTo(matrices, player, 1.75f);
		// A little bob on every step, and a lunge forward to bite on a hit
		matrices.translate(0, Math.abs(Math.sin(walkPos * 0.6662f)) * 0.04f * walk, 0);
		float bite = (float) Math.sin(swing * Math.PI) * 14;
		matrices.pushPose();
		matrices.translate(0, 0.9, 0);
		matrices.mulPose(Axis.XP.rotationDegrees(bite));
		matrices.translate(0, -0.9, 0);
		shark.draw(quads, matrices.last());
		// The tail swishes side to side, harder while he walks
		matrices.pushPose();
		matrices.translate(0, 1.05, -0.68);
		float tail = (float) Math.sin(age * 0.18f + walkPos * 0.5f) * (10 + 25 * walk);
		matrices.mulPose(Axis.YP.rotationDegrees(tail));
		sharkTail.draw(quads, matrices.last());
		matrices.popPose();
		matrices.popPose();
		// Three legs in blue sneakers: the back one steps with the left
		limb(matrices, quads, sharkLeg, 0.17, 0.82, 0.22, stride(walkPos, walk, 0, 35), false);
		limb(matrices, quads, sharkLeg, -0.17, 0.82, 0.22, stride(walkPos, walk, (float) Math.PI, 35), true);
		limb(matrices, quads, sharkLeg, 0, 0.82, -0.38, stride(walkPos, walk, (float) Math.PI, 35), false);
	}

	// ---- Bombardiro Crocodilo

	private static void bombardiro(PoseStack matrices, VertexConsumer quads, Player player, Anim anim, float dt,
								   float walk, float walkPos, float age, float tickDelta) {
		boolean flying = player.isFallFlying() || player.getAbilities().flying || !player.onGround() && player.getDeltaMovement().y < -0.5;
		anim.wings = approach(anim.wings, flying ? 1 : 0, dt * 2.5f);
		float spread = smooth(anim.wings);
		scaleTo(matrices, player, 1.6f);
		// Taxis with a little rock on the ground, pitches with the flight path in the air
		float pitch = Mth.lerp(spread, stride(walkPos, walk, 0, 3), Mth.clamp(player.getViewXRot(tickDelta), -60, 60) * 0.8f);
		float bank = spread * (float) Math.sin(age * 0.05f) * 6;
		matrices.translate(0, 0.9, 0);
		matrices.mulPose(Axis.XP.rotationDegrees(pitch));
		matrices.mulPose(Axis.ZP.rotationDegrees(bank));
		matrices.translate(0, -0.9, 0);
		croc.draw(quads, matrices.last());
		if (spread < 0.5f) gear.draw(quads, matrices.last());
		// Wings swept back along the body on the ground, spread out to fly
		float sweep = 55 * (1 - spread);
		float propeller = age * (0.6f + 0.9f * Math.max(spread, walk)) * 57.3f;
		for (int side = -1; side <= 1; side += 2) {
			matrices.pushPose();
			matrices.translate(side * 0.2, 1.0, 0.05);
			if (side < 0) matrices.scale(-1, 1, 1);
			matrices.mulPose(Axis.YP.rotationDegrees(sweep));
			matrices.mulPose(Axis.ZP.rotationDegrees(spread * 6));
			wing.draw(quads, matrices.last());
			matrices.translate(0.5, -0.06, 0.33);
			matrices.mulPose(Axis.ZP.rotationDegrees(propeller * side));
			prop.draw(quads, matrices.last());
			matrices.popPose();
		}
	}

	// ---- Ballerina Cappuccina

	private static void ballerina(PoseStack matrices, VertexConsumer quads, Player player, Anim anim, float dt,
								  float walk, float walkPos, float age) {
		// Pirouettes while she sprints, winding up and down smoothly
		anim.spinSpeed = approach(anim.spinSpeed, player.isSprinting() ? 900 : 0, dt * 1800);
		anim.spin = (anim.spin + anim.spinSpeed * dt) % 360;
		if (anim.spinSpeed == 0 && anim.spin != 0) {
			// Settle back to facing forward
			float back = Mth.wrapDegrees(anim.spin);
			anim.spin = approach(back, 0, dt * 540);
		}
		boolean spinning = anim.spinSpeed > 100;
		scaleTo(matrices, player, 2.0f);
		matrices.mulPose(Axis.YP.rotationDegrees(anim.spin));
		// A gentle sway while she stands, on her toes
		matrices.mulPose(Axis.ZP.rotationDegrees((float) Math.sin(age * 0.08f) * 2));
		ballerina.draw(quads, matrices.last());
		float legs = spinning ? 0 : 28;
		limb(matrices, quads, ballerinaLeg, 0.07, 0.9, 0, stride(walkPos, walk, 0, legs), false);
		// Spinning: the other leg comes up into a passé
		limb(matrices, quads, ballerinaLeg, -0.07, 0.9, spinning ? 0.06 : 0, spinning ? -70 : stride(walkPos, walk, (float) Math.PI, legs), true);
	}

	// ---- Chimpanzini Bananini

	private static void chimpanzini(PoseStack matrices, VertexConsumer quads, Player player, Anim anim, float dt,
									float walk, float walkPos, float swing) {
		// The peel opens when he crouches
		anim.peel = approach(anim.peel, player.isCrouching() ? 1 : 0, dt * 3);
		float open = smooth(anim.peel);
		scaleTo(matrices, player, 1.85f);
		matrices.translate(0, Math.abs(Math.sin(walkPos * 0.6662f)) * 0.03f * walk, 0);
		chimp.draw(quads, matrices.last());
		limb(matrices, quads, chimpLeg, 0.1, 0.42, 0, stride(walkPos, walk, 0, 40), false);
		limb(matrices, quads, chimpLeg, -0.1, 0.42, 0, stride(walkPos, walk, (float) Math.PI, 40), true);
		// Long arms swinging opposite the legs; the right one swings out on a hit
		float punch = -(float) Math.sin(swing * Math.PI) * 100;
		limb(matrices, quads, chimpArm, 0.22, 1.15, 0, stride(walkPos, walk, (float) Math.PI, 35) + punch, false);
		limb(matrices, quads, chimpArm, -0.22, 1.15, 0, stride(walkPos, walk, 0, 35), true);
		for (int i = 0; i < 3; i++) {
			matrices.pushPose();
			matrices.translate(0, 0.6, 0);
			matrices.mulPose(Axis.YP.rotationDegrees(i * 120));
			matrices.translate(0, 0, 0.22);
			matrices.mulPose(Axis.XP.rotationDegrees(open * 115));
			petal.draw(quads, matrices.last());
			matrices.popPose();
		}
	}

	private static float smooth(float t) {
		return t * t * (3 - 2 * t);
	}

	// ---------------------------------------------------------------- the characters

	private static Mesh shark, sharkTail, sharkLeg;
	private static Mesh croc, gear, wing, prop;
	private static Mesh ballerina, ballerinaLeg;
	private static Mesh chimp, chimpLeg, chimpArm, petal;

	private static final int BLACK = 0xFF141414, WHITE = 0xFFF4F4F4;

	private static void build() {
		buildShark();
		buildCroc();
		buildBallerina();
		buildChimp();
	}

	private static void buildShark() {
		int skin = 0xFF6F8FA8, belly = 0xFFEDEFF2, dark = 0xFF4A6378, mouth = 0xFF7A2230;
		shark = record(b -> {
			b.ellipsoid(0, 1.05, 0, 0.3, 0.33, 0.78, skin);
			b.ellipsoid(0, 0.96, 0.02, 0.25, 0.28, 0.7, belly);
			// Head and pointed snout
			b.ellipsoid(0, 1.08, 0.72, 0.22, 0.2, 0.28, skin);
			b.ellipsoid(0, 1.1, 0.92, 0.13, 0.12, 0.14, skin);
			// A wide grin full of teeth
			b.ellipsoid(0, 0.94, 0.78, 0.17, 0.045, 0.14, mouth);
			for (int i = -3; i <= 3; i++) {
				double a = i * 0.35;
				double x = 0.15 * Math.sin(a), z = 0.78 + 0.12 * Math.cos(a);
				b.ellipsoid(x, 0.965, z, 0.017, 0.028, 0.017, WHITE);
				b.ellipsoid(x, 0.915, z, 0.015, 0.024, 0.015, WHITE);
			}
			for (int side = -1; side <= 1; side += 2) {
				b.ellipsoid(side * 0.19, 1.17, 0.66, 0.05, 0.05, 0.05, BLACK);
				b.ellipsoid(side * 0.205, 1.19, 0.695, 0.015, 0.015, 0.015, WHITE);
				for (int g = 0; g < 3; g++) b.ellipsoid(side * 0.255, 1.05, 0.42 - g * 0.07, 0.015, 0.08, 0.012, dark);
				// Side fins
				b.slab(new Vec3[]{new Vec3(side * 0.24, 0.95, 0.32), new Vec3(side * 0.56, 0.7, 0.08), new Vec3(side * 0.24, 0.95, 0.04)}, 0.04, skin);
			}
			b.slab(new Vec3[]{new Vec3(0, 1.33, 0.15), new Vec3(0, 1.76, -0.22), new Vec3(0, 1.3, -0.32)}, 0.05, skin);
		});
		sharkTail = record(b -> {
			b.tube(new Vec3[]{new Vec3(0, 0, 0.05), new Vec3(0, 0.03, -0.3), new Vec3(0, 0.06, -0.5)}, new float[]{0.2f, 0.12f, 0.06f}, skin, 14, true);
			b.slab(new Vec3[]{new Vec3(0, 0.04, -0.42), new Vec3(0, 0.5, -0.82), new Vec3(0, 0.08, -0.62)}, 0.04, skin);
			b.slab(new Vec3[]{new Vec3(0, 0.02, -0.45), new Vec3(0, -0.26, -0.7), new Vec3(0, 0.03, -0.6)}, 0.04, skin);
		});
		int shoe = 0xFF2F6FE0, leg = 0xFF7E98AE;
		sharkLeg = record(b -> {
			b.tube(new Vec3[]{new Vec3(0, 0, 0), new Vec3(0, -0.36, 0.03), new Vec3(0, -0.66, 0)}, new float[]{0.08f, 0.068f, 0.058f}, leg, 12, true);
			b.ellipsoid(0, -0.36, 0.035, 0.07, 0.07, 0.07, leg);
			b.ellipsoid(0, -0.64, 0.02, 0.068, 0.03, 0.068, WHITE);
			b.ellipsoid(0, -0.7, 0.06, 0.085, 0.065, 0.16, shoe);
			b.ellipsoid(0, -0.72, 0.17, 0.07, 0.05, 0.065, shoe);
			b.ellipsoid(0, -0.775, 0.06, 0.092, 0.03, 0.175, WHITE);
			for (int side = -1; side <= 1; side += 2) {
				b.tube(new Vec3[]{new Vec3(side * 0.083, -0.735, -0.05), new Vec3(side * 0.088, -0.745, 0.06), new Vec3(side * 0.078, -0.715, 0.15)},
					new float[]{0.012f, 0.014f, 0.01f}, WHITE, 6, true);
			}
			for (int i = 0; i < 3; i++) b.ellipsoid(0, -0.645 - i * 0.015, 0.1 + i * 0.03, 0.04, 0.008, 0.01, WHITE);
		});
	}

	private static void buildCroc() {
		int plane = 0xFF6B7454, planeDark = 0xFF4E5540, green = 0xFF4F8A3A, greenDark = 0xFF3A6A2A, jaw = 0xFFC9C98A;
		int bomb = 0xFF3A3D40, wheel = 0xFF1E1E1E, red = 0xFFB03030;
		croc = record(b -> {
			b.tube(new Vec3[]{new Vec3(0, 1.0, 0.45), new Vec3(0, 1.02, 0.0), new Vec3(0, 1.05, -0.5), new Vec3(0, 1.15, -0.95)},
				new float[]{0.26f, 0.27f, 0.2f, 0.09f}, plane, 16, true);
			// The crocodile head on the nose, jaws open
			b.ellipsoid(0, 1.03, 0.5, 0.26, 0.24, 0.25, green);
			b.tube(new Vec3[]{new Vec3(0, 1.06, 0.62), new Vec3(0, 1.04, 0.95), new Vec3(0, 1.02, 1.2)}, new float[]{0.14f, 0.11f, 0.09f}, green, 14, true);
			b.tube(new Vec3[]{new Vec3(0, 0.9, 0.6), new Vec3(0, 0.88, 0.92), new Vec3(0, 0.86, 1.15)}, new float[]{0.12f, 0.09f, 0.075f}, jaw, 14, true);
			b.ellipsoid(0, 0.95, 0.85, 0.09, 0.03, 0.3, 0xFF8A2A2A);
			for (int k = 0; k < 6; k++) {
				double z = 0.68 + k * 0.09, x = 0.095 - k * 0.006;
				for (int side = -1; side <= 1; side += 2) {
					b.ellipsoid(side * x, 0.95, z, 0.015, 0.03, 0.015, WHITE);
					b.ellipsoid(side * (x - 0.01), 0.935, z + 0.045, 0.013, 0.026, 0.013, WHITE);
				}
			}
			for (int side = -1; side <= 1; side += 2) {
				b.ellipsoid(side * 0.12, 1.24, 0.55, 0.07, 0.07, 0.07, green);
				b.ellipsoid(side * 0.12, 1.27, 0.6, 0.045, 0.045, 0.045, 0xFFE8D23A);
				b.ellipsoid(side * 0.12, 1.27, 0.642, 0.01, 0.035, 0.008, BLACK);
				b.ellipsoid(side * 0.04, 1.11, 1.2, 0.02, 0.015, 0.02, greenDark);
				// Tailplane, bombs on pylons
				b.slab(new Vec3[]{new Vec3(0, 1.13, -0.75), new Vec3(side * 0.42, 1.15, -0.98), new Vec3(side * 0.42, 1.15, -1.08), new Vec3(0, 1.13, -1.02)}, 0.035, plane);
				b.tube(new Vec3[]{new Vec3(side * 0.12, 0.79, -0.1), new Vec3(side * 0.11, 0.86, -0.1)}, new float[]{0.02f, 0.02f}, planeDark, 6, true);
				b.ellipsoid(side * 0.12, 0.71, -0.1, 0.07, 0.07, 0.2, bomb);
				b.slab(new Vec3[]{new Vec3(side * 0.12, 0.71, -0.24), new Vec3(side * 0.12, 0.8, -0.34), new Vec3(side * 0.12, 0.62, -0.34)}, 0.015, bomb);
			}
			// Bumpy back, red stripe, tail fin
			for (double z = 0.25; z >= -0.75; z -= 0.14) b.ellipsoid(0, 1.27 - Math.max(0, -z - 0.5) * 0.15, z, 0.05, 0.04, 0.06, greenDark);
			b.slab(new Vec3[]{new Vec3(0, 1.15, -0.7), new Vec3(0, 1.58, -1.0), new Vec3(0, 1.55, -1.13), new Vec3(0, 1.15, -1.0)}, 0.04, plane);
			b.ellipsoid(0, 1.38, -0.98, 0.025, 0.06, 0.06, red);
		});
		gear = record(b -> {
			for (int side = -1; side <= 1; side += 2) {
				b.tube(new Vec3[]{new Vec3(side * 0.2, 0.85, 0.25), new Vec3(side * 0.25, 0.2, 0.28)}, new float[]{0.025f, 0.025f}, planeDark, 6, true);
				b.ellipsoid(side * 0.27, 0.15, 0.28, 0.05, 0.15, 0.15, wheel);
			}
			b.tube(new Vec3[]{new Vec3(0, 0.95, -0.8), new Vec3(0, 0.1, -0.82)}, new float[]{0.02f, 0.02f}, planeDark, 6, true);
			b.ellipsoid(0, 0.07, -0.82, 0.04, 0.07, 0.07, wheel);
		});
		wing = record(b -> {
			b.slab(new Vec3[]{new Vec3(0, 0, 0.22), new Vec3(1.05, 0.06, 0.02), new Vec3(1.05, 0.06, -0.16), new Vec3(0, 0, -0.32)}, 0.045, plane);
			b.ellipsoid(0.75, 0.072, -0.03, 0.1, 0.004, 0.1, red);
			b.ellipsoid(0.75, 0.076, -0.03, 0.05, 0.004, 0.05, WHITE);
			b.tube(new Vec3[]{new Vec3(0.5, -0.06, 0.28), new Vec3(0.5, -0.06, -0.25)}, new float[]{0.085f, 0.07f}, planeDark, 12, true);
		});
		prop = record(b -> {
			b.ellipsoid(0, 0, 0, 0.035, 0.035, 0.04, planeDark);
			for (int blade = 0; blade < 2; blade++) {
				double s = blade == 0 ? 1 : -1;
				b.slab(new Vec3[]{new Vec3(-0.025, 0, 0.01), new Vec3(0.025, 0, 0.01), new Vec3(0.02, s * 0.24, 0.01), new Vec3(-0.02, s * 0.24, 0.01)}, 0.01, BLACK);
			}
		});
	}

	private static void buildBallerina() {
		int cup = 0xFFF3EFE8, coffee = 0xFF6B4226, foam = 0xFFE8D2B0, leotard = 0xFFF2A7C3, tutu = 0xFFF7C6D9, skin = 0xFFF1C9A5;
		ballerina = record(b -> {
			b.ellipsoid(0, 1.07, 0, 0.14, 0.2, 0.1, leotard);
			b.ellipsoid(0, 0.92, 0, 0.11, 0.07, 0.08, leotard);
			// Tutu, two layers with a ruffled edge
			b.ellipsoid(0, 0.93, 0, 0.42, 0.05, 0.42, tutu);
			b.ellipsoid(0, 0.9, 0, 0.38, 0.05, 0.38, 0xFFFBD8E6);
			for (int i = 0; i < 18; i++) {
				double a = 2 * Math.PI * i / 18;
				b.ellipsoid(Math.sin(a) * 0.41, 0.935, Math.cos(a) * 0.41, 0.06, 0.04, 0.06, tutu);
			}
			b.tube(new Vec3[]{new Vec3(0, 1.22, 0), new Vec3(0, 1.31, 0)}, new float[]{0.045f, 0.04f}, skin, 10, true);
			// The cup for a head: saucer, cup (open on top), coffee with a foam heart, handle
			b.ellipsoid(0, 1.3, 0, 0.2, 0.025, 0.2, cup);
			b.tube(new Vec3[]{new Vec3(0, 1.3, 0), new Vec3(0, 1.46, 0), new Vec3(0, 1.62, 0)}, new float[]{0.14f, 0.18f, 0.2f}, cup, 20, false);
			b.ellipsoid(0, 1.31, 0, 0.14, 0.02, 0.14, cup);
			b.ring(0.2, 1.62, 0.016f, cup);
			b.ellipsoid(0, 1.6, 0, 0.19, 0.012, 0.19, coffee);
			b.ellipsoid(0.04, 1.613, -0.02, 0.05, 0.005, 0.05, foam);
			b.ellipsoid(-0.04, 1.613, -0.02, 0.05, 0.005, 0.05, foam);
			b.ellipsoid(0, 1.613, 0.04, 0.05, 0.005, 0.06, foam);
			b.tube(new Vec3[]{new Vec3(0.17, 1.56, 0), new Vec3(0.27, 1.54, 0), new Vec3(0.3, 1.46, 0), new Vec3(0.26, 1.38, 0), new Vec3(0.15, 1.37, 0)},
				new float[]{0.025f, 0.025f, 0.025f, 0.025f, 0.025f}, cup, 8, true);
			for (int side = -1; side <= 1; side += 2) {
				// Face on the cup
				b.ellipsoid(side * 0.06, 1.5, 0.178, 0.03, 0.036, 0.012, BLACK);
				b.ellipsoid(side * 0.068, 1.51, 0.188, 0.009, 0.009, 0.005, WHITE);
				b.ellipsoid(side * 0.11, 1.44, 0.15, 0.03, 0.018, 0.01, 0xFFF29AB0);
				// Arms raised in a ring over the cup, hands meeting at the top
				b.tube(new Vec3[]{new Vec3(side * 0.15, 1.2, 0), new Vec3(side * 0.27, 1.45, 0.02), new Vec3(side * 0.27, 1.75, 0.03), new Vec3(side * 0.06, 1.93, 0.03)},
					new float[]{0.038f, 0.033f, 0.03f, 0.027f}, skin, 10, true);
				b.ellipsoid(side * 0.035, 1.94, 0.03, 0.03, 0.04, 0.025, skin);
			}
			b.tube(new Vec3[]{new Vec3(-0.04, 1.42, 0.178), new Vec3(0, 1.405, 0.182), new Vec3(0.04, 1.42, 0.178)}, new float[]{0.008f, 0.008f, 0.008f}, 0xFF5A2A2A, 6, true);
		});
		ballerinaLeg = record(b -> {
			b.tube(new Vec3[]{new Vec3(0, 0, 0), new Vec3(0, -0.42, 0.01), new Vec3(0, -0.78, 0)}, new float[]{0.055f, 0.045f, 0.035f}, skin, 10, true);
			b.tube(new Vec3[]{new Vec3(0, -0.76, 0), new Vec3(0, -0.87, 0.015)}, new float[]{0.04f, 0.03f}, 0xFFE98FB0, 10, true);
			b.ellipsoid(0, -0.7, 0, 0.04, 0.008, 0.04, 0xFFE98FB0);
		});
	}

	private static void buildChimp() {
		int fur = 0xFF5A3A22, face = 0xFFD9B08C, tan = 0xFFB98A62, banana = 0xFFF2D84B, bananaIn = 0xFFF8F0C8;
		chimp = record(b -> {
			// The banana's bottom end, his legs sticking out under it
			b.ellipsoid(0, 0.55, 0, 0.27, 0.22, 0.25, banana);
			b.ellipsoid(0, 0.34, 0, 0.05, 0.05, 0.05, 0xFF4A3A1E);
			b.ellipsoid(0, 0.95, 0, 0.2, 0.3, 0.17, fur);
			b.ellipsoid(0, 0.92, 0.06, 0.14, 0.22, 0.13, tan);
			b.ellipsoid(0, 1.45, 0, 0.2, 0.19, 0.18, fur);
			b.ellipsoid(0, 1.42, 0.1, 0.15, 0.14, 0.1, face);
			b.ellipsoid(0, 1.36, 0.16, 0.1, 0.07, 0.07, face);
			b.ellipsoid(0, 1.52, 0.15, 0.14, 0.03, 0.06, fur);
			for (int side = -1; side <= 1; side += 2) {
				b.ellipsoid(side * 0.06, 1.47, 0.19, 0.03, 0.03, 0.02, WHITE);
				b.ellipsoid(side * 0.06, 1.47, 0.207, 0.017, 0.017, 0.006, BLACK);
				b.ellipsoid(side * 0.025, 1.38, 0.225, 0.01, 0.008, 0.006, 0xFF3A2414);
				b.ellipsoid(side * 0.2, 1.46, 0, 0.03, 0.06, 0.05, face);
			}
			b.tube(new Vec3[]{new Vec3(-0.05, 1.33, 0.215), new Vec3(0, 1.32, 0.226), new Vec3(0.05, 1.33, 0.215)}, new float[]{0.009f, 0.009f, 0.009f}, 0xFF3A2414, 6, true);
		});
		chimpLeg = record(b -> {
			b.tube(new Vec3[]{new Vec3(0, 0, 0), new Vec3(0, -0.2, 0.03), new Vec3(0, -0.36, 0)}, new float[]{0.065f, 0.055f, 0.05f}, fur, 10, true);
			b.ellipsoid(0, -0.39, 0.06, 0.06, 0.035, 0.1, face);
		});
		chimpArm = record(b -> {
			b.tube(new Vec3[]{new Vec3(0, 0, 0), new Vec3(0.05, -0.25, 0.03), new Vec3(0.04, -0.5, 0.06)}, new float[]{0.055f, 0.05f, 0.045f}, fur, 10, true);
			b.ellipsoid(0.04, -0.55, 0.07, 0.05, 0.06, 0.05, face);
		});
		// One peel, from its base up, curling in at the tip over his shoulders
		petal = record(b -> b.strip(
			new Vec3[]{new Vec3(0, 0, 0), new Vec3(0, 0.2, 0.03), new Vec3(0, 0.4, 0.01), new Vec3(0, 0.58, -0.04), new Vec3(0, 0.66, -0.08)},
			new float[]{0.16f, 0.17f, 0.15f, 0.09f, 0.015f}, 0.012f, banana, bananaIn));
	}

	// ---------------------------------------------------------------- meshes

	private record Mesh(float[] positions, int[] colors) {
		void draw(VertexConsumer quads, PoseStack.Pose pose) {
			for (int i = 0, p = 0; i < colors.length; i++, p += 3) quads.addVertex(pose, positions[p], positions[p + 1], positions[p + 2]).setColor(colors[i]);
		}
	}

	private static Mesh record(Consumer<Builder> build) {
		Builder builder = new Builder();
		build.accept(builder);
		return new Mesh(builder.positions.toFloatArray(), builder.colors.toIntArray());
	}

	/** Collects quads (four vertices each), lit per vertex from a fixed light. */
	private static final class Builder {
		final it.unimi.dsi.fastutil.floats.FloatArrayList positions = new it.unimi.dsi.fastutil.floats.FloatArrayList();
		final it.unimi.dsi.fastutil.ints.IntArrayList colors = new it.unimi.dsi.fastutil.ints.IntArrayList();

		void vertex(Vec3 at, int color) {
			vertex(at.x, at.y, at.z, color);
		}

		void vertex(double x, double y, double z, int color) {
			positions.add((float) x);
			positions.add((float) y);
			positions.add((float) z);
			colors.add(color);
		}

		void ellipsoid(double cx, double cy, double cz, double rx, double ry, double rz, int color) {
			double size = Math.max(rx, Math.max(ry, rz));
			int slices = size > 0.15 ? 18 : size > 0.05 ? 12 : 8;
			ellipsoid(cx, cy, cz, rx, ry, rz, color, slices, Math.max(5, slices * 2 / 3));
		}

		void ellipsoid(double cx, double cy, double cz, double rx, double ry, double rz, int color, int slices, int stacks) {
			for (int stack = 0; stack < stacks; stack++) {
				double p0 = -Math.PI / 2 + Math.PI * stack / stacks;
				double p1 = -Math.PI / 2 + Math.PI * (stack + 1) / stacks;
				for (int slice = 0; slice < slices; slice++) {
					double t0 = 2 * Math.PI * slice / slices;
					double t1 = 2 * Math.PI * (slice + 1) / slices;
					ellipsoidVertex(cx, cy, cz, rx, ry, rz, p0, t0, color);
					ellipsoidVertex(cx, cy, cz, rx, ry, rz, p0, t1, color);
					ellipsoidVertex(cx, cy, cz, rx, ry, rz, p1, t1, color);
					ellipsoidVertex(cx, cy, cz, rx, ry, rz, p1, t0, color);
				}
			}
		}

		private void ellipsoidVertex(double cx, double cy, double cz, double rx, double ry, double rz, double phi, double theta, int color) {
			double ux = Math.cos(phi) * Math.cos(theta), uy = Math.sin(phi), uz = Math.cos(phi) * Math.sin(theta);
			Vec3 normal = new Vec3(ux / rx, uy / ry, uz / rz).normalize();
			vertex(cx + rx * ux, cy + ry * uy, cz + rz * uz, lit(color, normal));
		}

		/** A smooth tube through {@code path} with the given radius at each point; {@code caps} rounds the ends. */
		void tube(Vec3[] path, float[] radii, int color, int sides, boolean caps) {
			int n = path.length;
			Vec3[][] rings = new Vec3[n][sides];
			Vec3[][] normals = new Vec3[n][sides];
			for (int i = 0; i < n; i++) {
				Vec3 tangent = path[Math.min(n - 1, i + 1)].subtract(path[Math.max(0, i - 1)]).normalize();
				Vec3 reference = Math.abs(tangent.z) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 0, 1);
				Vec3 u = tangent.cross(reference).normalize();
				Vec3 v = tangent.cross(u).normalize();
				for (int side = 0; side < sides; side++) {
					double angle = 2 * Math.PI * side / sides;
					Vec3 out = u.scale(Math.cos(angle)).add(v.scale(Math.sin(angle)));
					normals[i][side] = out;
					rings[i][side] = path[i].add(out.scale(radii[i]));
				}
			}
			for (int i = 0; i < n - 1; i++) {
				for (int side = 0; side < sides; side++) {
					int next = (side + 1) % sides;
					vertex(rings[i][side], lit(color, normals[i][side]));
					vertex(rings[i][next], lit(color, normals[i][next]));
					vertex(rings[i + 1][next], lit(color, normals[i + 1][next]));
					vertex(rings[i + 1][side], lit(color, normals[i + 1][side]));
				}
			}
			if (caps) {
				for (int end : new int[]{0, n - 1}) {
					ellipsoid(path[end].x, path[end].y, path[end].z, radii[end], radii[end], radii[end], color, sides, 6);
				}
			}
		}

		/** A flat ring (a rim) of radius {@code r} at height {@code y}, as a tube {@code thickness} thick. */
		void ring(double r, double y, float thickness, int color) {
			Vec3[] path = new Vec3[33];
			float[] radii = new float[33];
			for (int i = 0; i < 33; i++) {
				double a = 2 * Math.PI * i / 32;
				path[i] = new Vec3(Math.sin(a) * r, y, Math.cos(a) * r);
				radii[i] = thickness;
			}
			tube(path, radii, color, 8, false);
		}

		/** A flat convex polygon (points in order) given {@code thickness}: fins, wings, blades. */
		void slab(Vec3[] polygon, double thickness, int color) {
			int n = polygon.length;
			Vec3 normal = polygon[1].subtract(polygon[0]).cross(polygon[2].subtract(polygon[0])).normalize();
			Vec3 half = normal.scale(thickness / 2);
			Vec3[] top = new Vec3[n], bottom = new Vec3[n];
			for (int i = 0; i < n; i++) {
				top[i] = polygon[i].add(half);
				bottom[i] = polygon[i].subtract(half);
			}
			int topColor = lit(color, normal), bottomColor = lit(color, normal.scale(-1));
			for (int i = 1; i < n - 1; i++) {
				vertex(top[0], topColor);
				vertex(top[i], topColor);
				vertex(top[i + 1], topColor);
				vertex(top[i + 1], topColor);
				vertex(bottom[0], bottomColor);
				vertex(bottom[i + 1], bottomColor);
				vertex(bottom[i], bottomColor);
				vertex(bottom[i], bottomColor);
			}
			for (int i = 0; i < n; i++) {
				int j = (i + 1) % n;
				Vec3 edge = polygon[j].subtract(polygon[i]);
				int sideColor = lit(color, edge.cross(normal).normalize());
				vertex(top[i], sideColor);
				vertex(top[j], sideColor);
				vertex(bottom[j], sideColor);
				vertex(bottom[i], sideColor);
			}
		}

		/**
		 * A thin curved strip along {@code path} (width across X, {@code halfWidths} at each point),
		 * {@code outside} colour on the +Z side and {@code inside} on the other: a banana peel.
		 */
		void strip(Vec3[] path, float[] halfWidths, float thickness, int outside, int inside) {
			int n = path.length;
			Vec3 across = new Vec3(1, 0, 0);
			Vec3[] normals = new Vec3[n];
			for (int i = 0; i < n; i++) {
				Vec3 tangent = path[Math.min(n - 1, i + 1)].subtract(path[Math.max(0, i - 1)]).normalize();
				normals[i] = across.cross(tangent).normalize();
			}
			for (int i = 0; i < n - 1; i++) {
				for (int face = -1; face <= 1; face += 2) {
					int color = face > 0 ? outside : inside;
					Vec3 a = path[i].add(normals[i].scale(face * thickness)), b = path[i + 1].add(normals[i + 1].scale(face * thickness));
					int ca = face > 0 ? lit(color, normals[i]) : soft(color), cb = face > 0 ? lit(color, normals[i + 1]) : soft(color);
					vertex(a.add(across.scale(-halfWidths[i])), ca);
					vertex(a.add(across.scale(halfWidths[i])), ca);
					vertex(b.add(across.scale(halfWidths[i + 1])), cb);
					vertex(b.add(across.scale(-halfWidths[i + 1])), cb);
				}
				// The cut edges
				for (int side = -1; side <= 1; side += 2) {
					Vec3 out = across.scale(side);
					int c = lit(outside, out);
					vertex(path[i].add(out.scale(halfWidths[i])).add(normals[i].scale(thickness)), c);
					vertex(path[i + 1].add(out.scale(halfWidths[i + 1])).add(normals[i + 1].scale(thickness)), c);
					vertex(path[i + 1].add(out.scale(halfWidths[i + 1])).add(normals[i + 1].scale(-thickness)), c);
					vertex(path[i].add(out.scale(halfWidths[i])).add(normals[i].scale(-thickness)), c);
				}
			}
		}
	}

	/** The inside of a peel: evenly lit, so it reads as pale flesh from any side. */
	private static int soft(int color) {
		return lit(color, LIGHT.scale(0.6));
	}

	private static int lit(int color, Vec3 normal) {
		double facing = normal.dot(LIGHT);
		float light = (float) (0.5 + 0.55 * Math.max(0, facing));
		int r = Math.min(255, (int) (((color >> 16) & 0xFF) * light));
		int g = Math.min(255, (int) (((color >> 8) & 0xFF) * light));
		int b = Math.min(255, (int) ((color & 0xFF) * light));
		return (color & 0xFF000000) | (r << 16) | (g << 8) | b;
	}
}
