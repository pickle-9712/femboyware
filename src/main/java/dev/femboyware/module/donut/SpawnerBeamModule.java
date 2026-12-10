package dev.femboyware.module.donut;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.femboyware.event.Render3DEvent;
import dev.femboyware.manager.WaypointManager;
import dev.femboyware.module.Category;
import dev.femboyware.module.Module;
import dev.femboyware.setting.BoolSetting;
import dev.femboyware.setting.ColorSetting;
import dev.femboyware.setting.NumberSetting;
import dev.femboyware.util.ChatUtil;
import dev.femboyware.util.Mc;
import dev.femboyware.util.RenderUtil;
import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Draws a red beam on mob spawners and labels their type. Spawners it has seen are saved per server
 * and dimension, so their beams stay up after their chunks unload. Ported as close to 1:1 as
 * possible from a friend's Meteor addon, with their permission.
 */
public class SpawnerBeamModule extends Module {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Type FILE_TYPE = new TypeToken<Map<String, Map<String, String>>>() {}.getType();
	private static final String UNKNOWN = "Unknown";
	private static final int BOTTOM_Y = -64;

	private final NumberSetting beamWidth = add(new NumberSetting("Beam Width", "Thickness of the beam in blocks", 0.3, 0.05, 1.0, 0.01));
	private final ColorSetting beamColor = add(new ColorSetting("Beam Color", "Color of the beam", 0x78FF0000));
	private final ColorSetting lineColor = add(new ColorSetting("Line Color", "Color of the beam outline", 0xFFFF0000));
	private final BoolSetting showLabel = add(new BoolSetting("Show Spawner Type", "Show the spawner type above each spawner", true));
	private final NumberSetting labelScale = add(new NumberSetting("Text Size", "Size of the text", 1.2, 0.5, 4.0, 0.1)).visibleWhen(showLabel::get);
	private final ColorSetting labelColor = add(new ColorSetting("Text Color", "Color of the text", 0xFFFFFFFF)).visibleWhen(showLabel::get);

	private Map<String, Map<String, String>> saved = new HashMap<>();
	private final Map<BlockPos, String> known = new LinkedHashMap<>();
	private String currentKey;
	private boolean dirty;
	private int saveTimer;

	public SpawnerBeamModule() {
		super("Spawner Beam", "Draws a red beam on mob spawners and labels their type", Category.ESP);
	}

	@Override
	protected void onEnable() {
		loadFile();
		currentKey = null;
		known.clear();
	}

	@Override
	protected void onDisable() {
		saveFile();
		known.clear();
		currentKey = null;
	}

	@Override
	public void onTick() {
		if (mc.level == null || mc.player == null) return;
		String key = worldKey();
		if (key == null) return;
		if (!key.equals(currentKey)) {
			saveFile();
			currentKey = key;
			known.clear();
			Map<String, String> map = saved.get(key);
			if (map != null) {
				for (Map.Entry<String, String> e : map.entrySet()) {
					BlockPos pos = parsePos(e.getKey());
					if (pos != null) known.put(pos, e.getValue());
				}
			}
		}

		int chunks = mc.options.renderDistance().get() + 1;
		int cx = Mc.chunkX(mc.player.chunkPosition()), cz = Mc.chunkZ(mc.player.chunkPosition());
		for (int dx = -chunks; dx <= chunks; dx++) {
			for (int dz = -chunks; dz <= chunks; dz++) {
				if (!mc.level.getChunkSource().hasChunk(cx + dx, cz + dz)) continue;
				LevelChunk chunk = mc.level.getChunk(cx + dx, cz + dz);
				for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
					if (!(blockEntity instanceof SpawnerBlockEntity spawner)) continue;
					BlockPos pos = blockEntity.getBlockPos().immutable();
					String type = readType(spawner, pos);
					String old = known.get(pos);
					if (old == null || !type.equals(UNKNOWN) && !type.equals(old)) {
						known.put(pos, type);
						dirty = true;
					}
				}
			}
		}

		Iterator<BlockPos> it = known.keySet().iterator();
		while (it.hasNext()) {
			BlockPos pos = it.next();
			if (mc.level.getChunkSource().hasChunk(pos.getX() >> 4, pos.getZ() >> 4) && !mc.level.getBlockState(pos).is(Blocks.SPAWNER)) {
				it.remove();
				dirty = true;
			}
		}

		if (dirty && ++saveTimer >= 100) saveFile();
	}

	@Override
	public void onRender3D(Render3DEvent event) {
		if (mc.level == null || mc.player == null || known.isEmpty()) return;
		double top = mc.level.getMinY() + mc.level.getHeight();
		double bottom = Math.max(BOTTOM_Y, mc.level.getMinY());
		double half = beamWidth.get() / 2.0;
		Vec3 cam = event.camera().pos;
		for (Map.Entry<BlockPos, String> entry : known.entrySet()) {
			BlockPos pos = entry.getKey();
			if (!inRange(pos)) continue;
			double cx = pos.getX() + 0.5;
			double cz = pos.getZ() + 0.5;
			RenderUtil.drawBox(event, new AABB(cx - half, bottom, cz - half, cx + half, top, cz + half), beamColor.get(), lineColor.get(), 1.0f);
			if (showLabel.get()) {
				Vec3 labelPos = new Vec3(cx, pos.getY() + 1.6, cz);
				// Kept the same size on screen at any distance, like a nametag
				float scale = (float) (labelScale.get() * 0.4 * Math.max(1.0, cam.distanceTo(labelPos) / 6.0));
				RenderUtil.drawText(event, entry.getValue() + " Spawner", labelPos, labelColor.get(), scale);
			}
		}
	}

	private boolean inRange(BlockPos pos) {
		double dx = pos.getX() + 0.5 - mc.player.getX();
		double dz = pos.getZ() + 0.5 - mc.player.getZ();
		double max = mc.options.renderDistance().get() * 16.0;
		return dx * dx + dz * dz <= max * max;
	}

	private String readType(SpawnerBlockEntity spawner, BlockPos pos) {
		Entity entity = spawner.getSpawner().getOrCreateDisplayEntity(mc.level, pos);
		return entity == null ? UNKNOWN : entity.getType().getDescription().getString();
	}

	private String worldKey() {
		String name = WaypointManager.currentWorld();
		return name == null || name.isEmpty() || name.equals("unknown") ? null : name + "|" + mc.level.dimension().identifier();
	}

	private static BlockPos parsePos(String s) {
		try {
			String[] p = s.split(",");
			return new BlockPos(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
		} catch (Exception e) {
			return null;
		}
	}

	private static Path file() {
		return FabricLoader.getInstance().getGameDir().resolve("femboyware").resolve("lootdrop-spawners.json");
	}

	private void loadFile() {
		saved = new HashMap<>();
		Path path = file();
		if (!Files.exists(path)) return;
		try {
			Map<String, Map<String, String>> loaded = GSON.fromJson(Files.readString(path), FILE_TYPE);
			if (loaded != null) saved = loaded;
		} catch (Exception e) {
			ChatUtil.info("Couldn't read the saved spawner list.");
		}
	}

	private void saveFile() {
		saveTimer = 0;
		if (!dirty) return;
		dirty = false;
		if (currentKey == null) return;
		Map<String, String> map = new LinkedHashMap<>();
		for (Map.Entry<BlockPos, String> e : known.entrySet()) {
			BlockPos p = e.getKey();
			map.put(p.getX() + "," + p.getY() + "," + p.getZ(), e.getValue());
		}
		if (map.isEmpty()) saved.remove(currentKey);
		else saved.put(currentKey, map);
		try {
			Files.createDirectories(file().getParent());
			Files.writeString(file(), GSON.toJson(saved, FILE_TYPE));
		} catch (IOException e) {
			ChatUtil.info("Couldn't save the spawner list.");
		}
	}
}
