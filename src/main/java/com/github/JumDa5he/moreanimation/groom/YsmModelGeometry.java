package com.github.JumDa5he.moreanimation.groom;

import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.raw.pojo.Bone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.raw.pojo.RawGeoModel;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.raw.pojo.UvUnion;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.raw.pojo.MinecraftGeometry;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.render.built.GeoMesh;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;
import net.minecraft.client.Minecraft;
import org.joml.Vector3f;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 抓取和接触使用同一份只读模型资料。只在客户端绑定时访问，缓存不持有实体或运行时骨骼。
 * 骨上的方块本来就在本地坐标系中，直接按骨处理即可，无需另外构造可播放的整棵模型树。
 */
public final class YsmModelGeometry {
    // 仅本地命中和接触读取这份副本。贴图坐标与方块角点无关，跳过逐面数组，保留网格构建器要求的占位坐标。
    private static final Gson GEOMETRY = new GsonBuilder().registerTypeAdapter(UvUnion.class, new TypeAdapter<UvUnion>() {
        private final UvUnion empty = placeholder();

        private UvUnion placeholder() {
            var uv = new UvUnion();
            uv.isBoxUV = true;
            uv.boxUVCoords = new double[2];
            return uv;
        }

        @Override
        public UvUnion read(JsonReader input) throws IOException {
            var token = input.peek();
            input.skipValue();
            return token == JsonToken.BEGIN_ARRAY || token == JsonToken.BEGIN_OBJECT ? empty : null;
        }

        @Override
        public void write(JsonWriter out, UvUnion uv) {
            throw new UnsupportedOperationException("碰撞几何只读");
        }
    }).create();

    private static final long MAX_FILE = 16L << 20, CACHE_BYTES = 4L << 20;
    private static final Map<Path, Entry> FILES = new LinkedHashMap<>(8, .75f, true);
    private record Entry(long size, FileTime modified, YsmModelGeometry geometry) {}
    private final MinecraftGeometry model;
    private List<GeometryProfiles.Variant> shapes;

    private YsmModelGeometry(MinecraftGeometry model) {
        this.model = model;
    }

    public static YsmModelGeometry local(String category, String id) throws IOException {
        if (!category.equals("custom") && !category.equals("builtin")) return null;
        var root = Minecraft.getInstance().gameDirectory.toPath().resolve("config/yes_steve_model")
                .resolve(category).toAbsolutePath().normalize();
        var path = root.resolve(id).resolve("models/main.json").normalize();
        if (!path.startsWith(root) || !Files.isRegularFile(path)) return null;
        var file = Files.readAttributes(path, BasicFileAttributes.class);
        if (file.size() > MAX_FILE) return null;
        var entry = FILES.get(path);
        if (entry != null && entry.size == file.size() && entry.modified.equals(file.lastModifiedTime()))
            return entry.geometry;
        FILES.remove(path);
        try (var stream = Files.newInputStream(path)) {
            var loaded = read(stream);
            // 同时限制文件数与原文件总字节数，超大模型只供当次使用。
            if (file.size() <= CACHE_BYTES) {
                long bytes = file.size();
                for (var old : FILES.values()) bytes += old.size;
                var it = FILES.values().iterator();
                while ((FILES.size() >= 8 || bytes > CACHE_BYTES) && it.hasNext()) {
                    bytes -= it.next().size;
                    it.remove();
                }
                FILES.put(path, new Entry(file.size(), file.lastModifiedTime(), loaded));
            }
            return loaded;
        }
    }

    static YsmModelGeometry read(InputStream input) throws IOException {
        var reader = new JsonReader(new InputStreamReader(input, StandardCharsets.UTF_8));
        RawGeoModel data = GEOMETRY.fromJson(reader, RawGeoModel.class);
        var models = data == null ? null : data.getMinecraftGeometry();
        if (models == null || models.length == 0 || models[0].getBones() == null)
            throw new IOException("模型没有骨架");
        return new YsmModelGeometry(models[0]);
    }

    static void clear() {
        FILES.clear();
    }

    /** 仅供几何绑定只读，保留文件中的骨骼顺序和原始局部坐标，不含真实贴图坐标。 */
    public Bone[] bones() {
        return model.getBones();
    }

    Map<String, GroomingYsm.Shape> select(Map<String, ILocationBone> actual) {
        if (shapes == null) shapes = List.of(new GeometryProfiles.Variant("", bake()));
        return GeometryProfiles.select(shapes, "", actual);
    }

    Map<String, GroomingYsm.Shape> bake() {
        var result = new TreeMap<String, GroomingYsm.Shape>();
        for (var bone : bones()) {
            var p = bone.getPivot();
            var pivot = new Vector3f((float) -p[0], (float) p[1], (float) p[2]);
            String parent = bone.getParent() == null ? "" : bone.getParent();
            var shape = new GroomingYsm.Shape(bone.getName(), parent, pivot, corners(bone));
            if (result.put(bone.getName(), shape) != null) throw new IllegalArgumentException("骨骼名称重复");
        }
        for (var bone : result.values()) {
            if (!bone.parent().isEmpty() && !result.containsKey(bone.parent())) throw new IllegalArgumentException("缺少父骨骼");
        }
        return Map.copyOf(result);
    }

    private List<Vector3f[]> corners(Bone bone) {
        var cubes = bone.getCubes();
        if (cubes == null || cubes.length == 0) return List.of();
        var builder = new GeoMesh.GeoMeshBuilder(cubes.length);
        double inflate = bone.getInflate() == null ? 0 : bone.getInflate();
        for (var cube : cubes) builder.addCube(cube, model.getProperties(), inflate, bone.getMirror());
        var mesh = builder.build();
        var result = new ArrayList<Vector3f[]>(cubes.length);
        for (int i = 0; i < mesh.getCubeCount(); i++) {
            var points = new Vector3f[8];
            for (int k = 0; k < 8; k++) {
                var point = new Vector3f(mesh.position(i));
                if ((k & 1) != 0) point.add(mesh.dx(i));
                if ((k & 2) != 0) point.add(mesh.dy(i));
                if ((k & 4) != 0) point.add(mesh.dz(i));
                points[k] = point;
            }
            result.add(points);
        }
        return List.copyOf(result);
    }
}
