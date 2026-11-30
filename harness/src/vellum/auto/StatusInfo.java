package vellum.auto;

import java.util.Map;
import net.fabricmc.loader.vellum.JSONParser;

public record StatusInfo(String loader, String pack, String packId, int mods, String icon) {
    public String json() {
        return "{\"loader\":" + Manifest.quote(loader) + ",\"pack\":" + Manifest.quote(pack) + ",\"id\":" + Manifest.quote(packId)
                + ",\"mods\":" + mods + ",\"icon\":" + Manifest.quote(icon) + "}";
    }

    public static StatusInfo parse(String json) {
        try {
            Map<String, Object> o = JSONParser.parseObject(json);
            String loader = o.get("loader") instanceof String s ? s : "vellum";
            String pack = o.get("pack") instanceof String s ? s : "";
            String id = o.get("id") instanceof String s ? s : "";
            int mods = o.get("mods") instanceof Number n ? n.intValue() : 0;
            String icon = o.get("icon") instanceof String s ? s : "";
            return new StatusInfo(clip(loader, 16), clip(pack, 48), clip(id, 64), Math.max(0, mods), clip(icon, 48_000));
        } catch (RuntimeException e) {
            return null;
        }
    }

    static String clip(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }
}
