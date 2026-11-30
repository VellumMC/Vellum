import java.lang.reflect.Method;

final class ClientSession {
    private ClientSession() {
    }

    record State(String kind, String address, String name, String type, String level) {
        String describe() {
            return kind.equals("multiplayer") ? "server " + address : "world " + level;
        }
    }

    static Object field(Object o, String name) throws ReflectiveOperationException {
        java.lang.reflect.Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    static State capture(Object mc) {
        try {
            Object server = mc.getClass().getMethod("getCurrentServer").invoke(mc);
            if (server != null) {
                Object type = server.getClass().getMethod("type").invoke(server);
                return new State("multiplayer", (String) server.getClass().getField("ip").get(server), (String) server.getClass().getField("name").get(server),
                        ((Enum<?>) type).name(), null);
            }
            Object local = mc.getClass().getMethod("getSingleplayerServer").invoke(mc);
            if (local != null) {
                Class<?> ms = Class.forName("net.minecraft.server.MinecraftServer", true, mc.getClass().getClassLoader());
                java.lang.reflect.Field f = ms.getDeclaredField("storageSource");
                f.setAccessible(true);
                Object access = f.get(local);
                return new State("singleplayer", null, null, null, (String) access.getClass().getMethod("getLevelId").invoke(access));
            }
        } catch (Throwable t) {
            BootLoop.ERR.println("  session capture failed: " + t);
        }
        return null;
    }

    static boolean restore(Object mc, ClassLoader loader, State s) {
        try {
            vellum.hooks.ReloadState.rejoin = "Rejoining " + s.describe();
            mc.getClass().getMethod("execute", Runnable.class).invoke(mc, (Runnable) () -> {
                try {
                    if (s.kind().equals("multiplayer")) {
                        connect(mc, loader, s);
                    } else {
                        Object flows = mc.getClass().getMethod("createWorldOpenFlows").invoke(mc);
                        flows.getClass().getMethod("openWorld", String.class, Runnable.class).invoke(flows, s.level(), (Runnable) () -> {
                        });
                    }
                } catch (Throwable t) {
                    BootLoop.ERR.println("  session restore failed: " + t);
                }
            });
            return true;
        } catch (Throwable t) {
            BootLoop.ERR.println("  session restore could not be scheduled: " + t);
            return false;
        }
    }

    static void connect(Object mc, ClassLoader loader, State s) throws Exception {
        Class<?> dataClass = Class.forName("net.minecraft.client.multiplayer.ServerData", true, loader);
        Class<?> typeClass = Class.forName("net.minecraft.client.multiplayer.ServerData$Type", true, loader);
        @SuppressWarnings({"unchecked", "rawtypes"})
        Object type = Enum.valueOf((Class) typeClass, s.type());
        Object data = dataClass.getConstructor(String.class, String.class, typeClass).newInstance(s.name(), s.address(), type);
        Object address = Class.forName("net.minecraft.client.multiplayer.resolver.ServerAddress", true, loader).getMethod("parseString", String.class)
                .invoke(null, s.address());
        Object gui = mc.getClass().getField("gui").get(mc);
        Object parent = gui.getClass().getMethod("screen").invoke(gui);
        Class<?> connect = Class.forName("net.minecraft.client.gui.screens.ConnectScreen", true, loader);
        for (Method m : connect.getMethods()) {
            if (m.getName().equals("startConnecting") && m.getParameterCount() == 6) {
                m.invoke(null, parent, mc, address, data, false, null);
                return;
            }
        }
        throw new NoSuchMethodException("ConnectScreen.startConnecting");
    }
}
