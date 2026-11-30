import bpy, bmesh, math, os, sys
from mathutils import Vector, Euler

out = sys.argv[sys.argv.index("--") + 1] if "--" in sys.argv else "vellum-render.png"
size = int(sys.argv[sys.argv.index("--") + 2]) if "--" in sys.argv and len(sys.argv) > sys.argv.index("--") + 2 else 2048

STOPS = ["#8A4DFF", "#4A5CFF", "#2DD4FF"]
GHOST = "#3B2F66"
GOLD = "#FFC13B"
GLOW = "#6A7CFF"
RING_RADIUS = 3.0
RING_MINOR = 0.15
VIEW = (-40, -50, 0)
DISTANCE = 16
MARGIN = 1.14


def lin(h):
    h = h.lstrip("#")
    c = [int(h[i:i + 2], 16) / 255 for i in (0, 2, 4)]
    return [x / 12.92 if x <= 0.04045 else ((x + 0.055) / 1.055) ** 2.4 for x in c]


def v_pts(scale, skew, thick):
    t = thick
    pts = [(-1.0, 1.0), (-1.0 + t, 1.0), (0.0, -0.05 + t * 0.2), (1.0 - t, 1.0), (1.0, 1.0), (t * 0.55, -1.0), (-t * 0.55, -1.0)]
    return [((x + skew * y) * scale, y * scale) for x, y in pts]


def poly_obj(name, pts, depth, material, bevel, loc):
    bm = bmesh.new()
    face = bm.faces.new([bm.verts.new((x, y, 0)) for x, y in pts])
    r = bmesh.ops.extrude_face_region(bm, geom=[face])
    for v in [e for e in r["geom"] if isinstance(e, bmesh.types.BMVert)]:
        v.co.z += depth
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    mesh = bpy.data.meshes.new(name)
    bm.to_mesh(mesh)
    bm.free()
    mesh.materials.append(material)
    o = bpy.data.objects.new(name, mesh)
    bpy.context.scene.collection.objects.link(o)
    o.location = loc
    b = o.modifiers.new("b", "BEVEL")
    b.width = bevel
    b.segments = 5
    b.limit_method = "ANGLE"
    return o


def gradient_material(stops, axis, lo, hi, rough, metal, emit, coat):
    m = bpy.data.materials.new("gradient")
    m.use_nodes = True
    nt = m.node_tree
    nt.nodes.clear()
    tc = nt.nodes.new("ShaderNodeTexCoord")
    sep = nt.nodes.new("ShaderNodeSeparateXYZ")
    mr = nt.nodes.new("ShaderNodeMapRange")
    mr.inputs["From Min"].default_value = lo
    mr.inputs["From Max"].default_value = hi
    mr.clamp = True
    ramp = nt.nodes.new("ShaderNodeValToRGB")
    ramp.color_ramp.elements.remove(ramp.color_ramp.elements[1])
    for i, s in enumerate(stops):
        pos = i / (len(stops) - 1)
        el = ramp.color_ramp.elements[0] if i == 0 else ramp.color_ramp.elements.new(pos)
        el.position = pos
        el.color = (*lin(s), 1)
    bs = nt.nodes.new("ShaderNodeBsdfPrincipled")
    bs.inputs["Roughness"].default_value = rough
    bs.inputs["Metallic"].default_value = metal
    bs.inputs["Coat Weight"].default_value = coat
    o = nt.nodes.new("ShaderNodeOutputMaterial")
    nt.links.new(tc.outputs["Object"], sep.inputs[0])
    nt.links.new(sep.outputs[{"X": 0, "Y": 1, "Z": 2}[axis]], mr.inputs[0])
    nt.links.new(mr.outputs[0], ramp.inputs[0])
    nt.links.new(ramp.outputs[0], bs.inputs["Base Color"])
    if emit > 0:
        nt.links.new(ramp.outputs[0], bs.inputs["Emission Color"])
        bs.inputs["Emission Strength"].default_value = emit
    nt.links.new(bs.outputs[0], o.inputs[0])
    return m


def plain_material(hexcol, rough, metal):
    m = bpy.data.materials.new("plain")
    m.use_nodes = True
    b = m.node_tree.nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = (*lin(hexcol), 1)
    b.inputs["Roughness"].default_value = rough
    b.inputs["Metallic"].default_value = metal
    return m


def add_lights():
    scene = bpy.context.scene
    sun = bpy.data.lights.new("sun", "SUN")
    sun.energy = 2.6
    so = bpy.data.objects.new("sun", sun)
    scene.collection.objects.link(so)
    so.rotation_euler = (math.radians(48), math.radians(8), math.radians(-35))
    for name, energy, loc, rot, spec in (("key", 900, (-5, -6, 8), (35, 0, -35), 7), ("rim", 500, (6, 5, 3), (70, 0, 135), 6)):
        a = bpy.data.lights.new(name, "AREA")
        a.energy = energy
        a.size = spec
        ao = bpy.data.objects.new(name, a)
        scene.collection.objects.link(ao)
        ao.location = loc
        ao.rotation_euler = [math.radians(x) for x in rot]
    w = bpy.data.worlds.new("world")
    scene.world = w
    w.use_nodes = True
    w.node_tree.nodes["Background"].inputs["Color"].default_value = (0.42, 0.38, 0.62, 1)
    w.node_tree.nodes["Background"].inputs["Strength"].default_value = 0.9


def glow_material():
    gm = bpy.data.materials.new("glow")
    gm.use_nodes = True
    nt = gm.node_tree
    nt.nodes.clear()
    em = nt.nodes.new("ShaderNodeEmission")
    em.inputs["Color"].default_value = (*lin(GLOW), 1)
    em.inputs["Strength"].default_value = 1.2
    tr = nt.nodes.new("ShaderNodeBsdfTransparent")
    mx = nt.nodes.new("ShaderNodeMixShader")
    mx.inputs["Fac"].default_value = 0.12
    o = nt.nodes.new("ShaderNodeOutputMaterial")
    nt.links.new(tr.outputs[0], mx.inputs[1])
    nt.links.new(em.outputs[0], mx.inputs[2])
    nt.links.new(mx.outputs[0], o.inputs[0])
    return gm


bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene
scene.render.engine = "BLENDER_EEVEE"
scene.render.film_transparent = True
scene.render.resolution_x = size
scene.render.resolution_y = size
scene.render.image_settings.file_format = "PNG"
scene.render.image_settings.color_mode = "RGBA"
scene.view_settings.view_transform = "Standard"
scene.view_settings.look = "None"
scene.eevee.taa_render_samples = 128
add_lights()

v = poly_obj("v", v_pts(1.7, 0.12, 0.6), 0.36, gradient_material(STOPS, "Y", 1.7, -1.7, 0.28, 0.15, 0.0, 0.6), 0.09, (0, 0, -0.18))
ghost = poly_obj("ghost", v_pts(1.7, 0.12, 0.6), 0.14, plain_material(GHOST, 0.5, 0.0), 0.04, (0.3, -0.3, -0.62))

orbit = []
bpy.ops.mesh.primitive_torus_add(major_radius=RING_RADIUS, minor_radius=RING_MINOR, major_segments=160, minor_segments=32)
ring = bpy.context.active_object
ring.rotation_euler = (math.radians(90), 0, 0)
ring.data.materials.append(gradient_material(STOPS, "X", -RING_RADIUS, RING_RADIUS, 0.22, 0.1, 0.5, 0.8))
bpy.ops.object.shade_smooth()
orbit.append(ring)

bpy.ops.mesh.primitive_torus_add(major_radius=RING_RADIUS, minor_radius=RING_MINOR * 2.3, major_segments=160, minor_segments=24)
halo = bpy.context.active_object
halo.rotation_euler = ring.rotation_euler
halo.data.materials.append(glow_material())
bpy.ops.object.shade_smooth()
orbit.append(halo)

bpy.ops.mesh.primitive_uv_sphere_add(radius=0.34, segments=48, ring_count=24)
dot = bpy.context.active_object
dot.data.materials.append(plain_material(GOLD, 0.18, 0.7))
angle = math.radians(35)
dot.location = Euler(ring.rotation_euler).to_matrix() @ Vector((RING_RADIUS * math.cos(angle), RING_RADIUS * math.sin(angle), 0))
bpy.ops.object.shade_smooth()
orbit.append(dot)

root = bpy.data.objects.new("orbit", None)
scene.collection.objects.link(root)
root.rotation_euler = [math.radians(a) for a in VIEW]
for o in orbit:
    o.parent = root
bpy.context.view_layer.update()

cd = bpy.data.cameras.new("cam")
cd.sensor_width = 36
cd.clip_end = 200
cam = bpy.data.objects.new("cam", cd)
scene.collection.objects.link(cam)
scene.camera = cam
pts = [o.matrix_world @ Vector(c) for o in (v, ghost, *orbit) for c in o.bound_box]
xs = [p.x for p in pts]
ys = [p.y for p in pts]
cam.location = ((max(xs) + min(xs)) / 2, (max(ys) + min(ys)) / 2, DISTANCE)
span = max(max(xs) - min(xs), max(ys) - min(ys))
cd.lens = 36 * DISTANCE / (span * MARGIN)

scene.render.filepath = out
bpy.ops.render.render(write_still=True)
