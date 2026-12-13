package com.nort8985.citygen

/** Axis aligned box used for solid collision. */
class Collider(
    val x0: Float, val y0: Float, val z0: Float,
    val x1: Float, val y1: Float, val z1: Float
)

/**
 * Walkable surface. axis: 0 flat, 1 sloped along X, 2 sloped along Z.
 */
class Support(
    val x0: Float, val z0: Float, val x1: Float, val z1: Float,
    private val h0: Float, private val h1: Float,
    private val axis: Int
) {
    fun heightAt(x: Float, z: Float): Float {
        return when (axis) {
            1 -> {
                val t = if (x1 - x0 > 0.0001f) (x - x0) / (x1 - x0) else 0f
                h0 + (h1 - h0) * t.coerceIn(0f, 1f)
            }
            2 -> {
                val t = if (z1 - z0 > 0.0001f) (z - z0) / (z1 - z0) else 0f
                h0 + (h1 - h0) * t.coerceIn(0f, 1f)
            }
            else -> h0
        }
    }

    fun inside(x: Float, z: Float): Boolean = x >= x0 && x <= x1 && z >= z0 && z <= z1
}

object InteractKind {
    const val ENTER_BUILDING = 0
    const val OPEN_APARTMENT = 1
    const val EXIT_TO_STREET = 2
    const val EXIT_TO_STAIRS = 3
}

class Interactable(
    val x: Float, val y: Float, val z: Float,
    val label: String,
    val kind: Int,
    val a: Int,
    val b: Int
)

object WorldKind {
    const val STREET = 0
    const val STAIRS = 1
    const val APARTMENT = 2
}

class World {
    val mesh = MeshBuilder(1 shl 18)
    /** textured surfaces: walls, roads, floors (drawn with the texture array bound) */
    val tex = MeshBuilder(1 shl 17)
    val colliders = ArrayList<Collider>()
    val supports = ArrayList<Support>()
    val interactables = ArrayList<Interactable>()

    var kind = WorldKind.STREET
    var title = ""
    var hint = ""
    var ambient = 0.55f
    var tintR = 1f
    var tintG = 1f
    var tintB = 1f
    var skyR = 0.62f
    var skyG = 0.76f
    var skyB = 0.92f
    var fogStart = 60f
    var fogEnd = 260f

    var spawnX = 0f
    var spawnY = 0f
    var spawnZ = 0f
    var spawnYaw = 0f

    fun solid(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float) {
        colliders.add(Collider(x0, y0, z0, x1, y1, z1))
    }

    fun flat(x0: Float, z0: Float, x1: Float, z1: Float, y: Float) {
        supports.add(Support(x0, z0, x1, z1, y, y, 0))
    }

    fun slopeZ(x0: Float, z0: Float, x1: Float, z1: Float, yAtZ0: Float, yAtZ1: Float) {
        supports.add(Support(x0, z0, x1, z1, yAtZ0, yAtZ1, 2))
    }

    fun interact(x: Float, y: Float, z: Float, label: String, kind: Int, a: Int, b: Int) {
        interactables.add(Interactable(x, y, z, label, kind, a, b))
    }
}

fun rgb(out: FloatArray, r: Float, g: Float, b: Float) {
    out[0] = r
    out[1] = g
    out[2] = b
}
