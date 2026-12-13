package com.nort8985.citygen

import kotlin.math.abs

/**
 * Interior generation: stairwells ("подъезд") and procedurally furnished apartments.
 * All geometry is built in local coordinates, the world origin sits in a corner of the room.
 */
object InteriorGen {

    private const val FH = CityGen.FLOOR_HEIGHT
    private const val STAIRW = 1.55f     // stair width
    private const val STAIRX0 = 0.32f
    private const val STAIRX1 = STAIRX0 + STAIRW
    private const val STAIRZ0 = 2.0f
    private const val STAIRZ1 = 8.0f
    private const val WW = 7.0f          // stairwell inner width  (x)
    private const val WD = 9.0f          // stairwell inner depth  (z)

    // ------------------------------------------------------------------ stairs

    fun stairwell(spec: BuildingSpec, floorIndex: Int, fromStreet: Boolean): World {
        val rng = Rng(spec.seed * 31L + 7717L)
        val w = World()
        w.kind = WorldKind.STAIRS
        w.ambient = 0.72f
        w.skyR = 0.10f
        w.skyG = 0.11f
        w.skyB = 0.13f
        w.fogStart = 60f
        w.fogEnd = 160f
        w.title = "${spec.label} · подъезд ${spec.id + 1}"
        w.hint = "Подойдите к двери квартиры и нажмите ВОЙТИ"

        val floors = spec.floors
        val totalH = floors * FH
        val nApt = spec.apartmentsPerFloor
        val wallCol = 0.80f
        val wallColG = 0.80f
        val wallColB = 0.76f

        // ground slab
        w.mesh.box(-0.2f, -0.3f, -0.2f, WW + 0.2f, 0f, WD + 0.2f, 0.42f, 0.41f, 0.39f)
        w.flat(0f, 0f, WW, WD, 0f)
        // ceramic floor of the entrance hall
        w.tex.rectYTex(0f, 0f, WW, WD, 0.012f, 0.72f, 0.70f, 0.66f, TexLayer.TILE, 0.5f)

        // ---- outer walls
        val doorX0 = 2.9f
        val doorX1 = 4.1f
        // front wall z in [-0.2, 0]
        w.tex.boxTex(-0.2f, 0f, -0.2f, doorX0, totalH, 0f, wallCol, wallColG, wallColB, TexLayer.WALL_A, 0.45f)
        w.tex.boxTex(doorX1, 0f, -0.2f, WW + 0.2f, totalH, 0f, wallCol, wallColG, wallColB, TexLayer.WALL_A, 0.45f)
        w.tex.boxTex(doorX0, 2.3f, -0.2f, doorX1, totalH, 0f, wallCol, wallColG, wallColB, TexLayer.WALL_A, 0.45f)
        // street door leaf
        w.mesh.box(doorX0 + 0.05f, 0f, -0.18f, doorX1 - 0.05f, 2.25f, -0.02f, 0.26f, 0.36f, 0.32f)
        w.mesh.glowBox(doorX0 + 0.45f, 0.9f, 0.02f, doorX0 + 0.95f, 1.75f, 0.08f, 0.70f, 0.80f, 0.86f)
        w.solid(-0.4f, 0f, -0.4f, WW + 0.4f, totalH, 0.02f)

        // left wall
        w.tex.boxTex(-0.2f, 0f, 0f, 0f, totalH, WD, wallCol * 0.96f, wallColG * 0.96f, wallColB * 0.94f, TexLayer.WALL_A, 0.45f)
        w.solid(-0.4f, 0f, 0f, 0.02f, totalH, WD)
        // back wall
        w.tex.boxTex(0f, 0f, WD, WW, totalH, WD + 0.2f, wallCol, wallColG, wallColB, TexLayer.WALL_A, 0.45f)
        w.solid(0f, 0f, WD - 0.02f, WW, totalH, WD + 0.4f)
        // right wall with apartment doors
        buildApartmentWall(w, spec, totalH, nApt, wallCol, wallColG, wallColB)

        // ---- per floor decoration + landings
        for (f in 0 until floors) {
            val y = f * FH
            // ceiling lamp
            w.mesh.glowBox(4.6f, y + 2.72f, 4.0f, 5.4f, y + 2.86f, 4.8f, 1.0f, 0.94f, 0.74f)
            // window on the back wall
            w.mesh.glowBox(4.0f, y + 1.2f, WD + 0.03f, 5.6f, y + 2.4f, WD + 0.07f, 0.78f, 0.86f, 0.95f)
            w.mesh.box(3.9f, y + 1.1f, WD - 0.02f, 5.7f, y + 1.2f, WD + 0.08f, 0.92f, 0.92f, 0.90f)
            // floor number plate
            w.mesh.glowBox(6.72f, y + 2.1f, 0.3f, 6.78f, y + 2.5f, 0.6f, 0.95f, 0.88f, 0.55f)
            if (f > 0) {
                // landing slab with a hole above the flight below
                w.tex.boxTex(STAIRX1, y - 0.26f, 0f, WW, y, WD, 0.78f, 0.76f, 0.72f, TexLayer.TILE, 0.5f)
                w.tex.boxTex(0f, y - 0.26f, 0f, STAIRX1, y, STAIRZ0, 0.78f, 0.76f, 0.72f, TexLayer.TILE, 0.5f)
                w.tex.boxTex(0f, y - 0.26f, STAIRZ1, STAIRX1, y, WD, 0.78f, 0.76f, 0.72f, TexLayer.TILE, 0.5f)
                w.flat(STAIRX1, 0f, WW, WD, y)
                w.flat(0f, 0f, STAIRX1, STAIRZ0, y)
                w.flat(0f, STAIRZ1, STAIRX1, WD, y)
            }
        }

        // top ceiling
        w.tex.boxTex(-0.2f, totalH, -0.2f, WW + 0.2f, totalH + 0.3f, WD + 0.2f, 0.86f, 0.85f, 0.83f, TexLayer.CEILING, 0.4f)

        // ---- flights of stairs
        for (k in 0 until floors - 1) {
            val y0 = k * FH
            val steps = 16
            val dz = (STAIRZ1 - STAIRZ0) / steps
            val rise = FH / steps
            for (i in 0 until steps) {
                val zTop = STAIRZ1 - i * dz
                val zBot = zTop - dz
                val top = y0 + (i + 1) * rise
                w.mesh.box(STAIRX0, y0, zBot, STAIRX1, top, zTop, 0.70f, 0.68f, 0.64f)
                // step nosing
                w.mesh.box(STAIRX0, top - 0.03f, zTop - 0.06f, STAIRX1, top, zTop, 0.82f, 0.80f, 0.76f)
                // handrail
                w.mesh.box(STAIRX1 - 0.09f, top + 0.86f, zTop - 0.06f, STAIRX1, top + 0.96f, zTop, 0.32f, 0.30f, 0.28f)
                if (i % 4 == 0) {
                    w.mesh.box(STAIRX1 - 0.07f, top, zTop - 0.05f, STAIRX1, top + 0.9f, zTop, 0.38f, 0.36f, 0.34f)
                }
            }
            // the flight itself as a smooth walkable ramp
            w.slopeZ(STAIRX0, STAIRZ0, STAIRX1, STAIRZ1, y0 + FH, y0)
            // balustrade collider keeps you from falling into the stair well
            w.solid(STAIRX1 - 0.02f, y0 - 0.3f, STAIRZ0, STAIRX1 + 0.12f, y0 + FH + 1.0f, STAIRZ1)
        }

        // ---- ground floor props
        val mailboxCol = rng.pick(3)
        val mbR = if (mailboxCol == 0) 0.42f else if (mailboxCol == 1) 0.52f else 0.38f
        val mbG = if (mailboxCol == 0) 0.48f else 0.42f
        val mbB = if (mailboxCol == 0) 0.55f else 0.36f
        w.mesh.box(0.4f, 0.9f, 0.02f, 2.6f, 1.85f, 0.22f, mbR, mbG, mbB)
        w.solid(0.4f, 0f, 0f, 2.6f, 1.85f, 0.25f)
        for (i in 0 until 6) {
            val bx = 0.55f + i * 0.34f
            w.mesh.box(bx, 1.05f, 0.22f, bx + 0.26f, 1.75f, 0.26f, 0.18f, 0.20f, 0.22f)
        }
        // door mat
        w.mesh.rectY(2.7f, 0.3f, 4.3f, 1.5f, 0.02f, true, 0.24f, 0.28f, 0.30f)
        // bench near the entrance
        w.mesh.box(5.2f, 0.42f, 0.1f, 6.6f, 0.52f, 0.55f, 0.42f, 0.30f, 0.20f)
        w.mesh.box(5.25f, 0.12f, 0.15f, 5.4f, 0.42f, 0.5f, 0.30f, 0.30f, 0.30f)
        w.mesh.box(6.4f, 0.12f, 0.15f, 6.55f, 0.42f, 0.5f, 0.30f, 0.30f, 0.30f)
        w.solid(5.2f, 0f, 0.1f, 6.6f, 0.55f, 0.55f)
        // plant in the corner
        w.mesh.box(6.4f, 0f, 8.2f, 6.8f, 0.45f, 8.6f, 0.16f, 0.30f, 0.20f)
        w.mesh.box(6.25f, 0.45f, 8.05f, 6.95f, 1.3f, 8.75f, 0.24f, 0.44f, 0.24f)
        w.solid(6.25f, 0f, 8.05f, 6.95f, 1.3f, 8.75f)
        // stairs sign
        w.mesh.glowBox(0.05f, 2.5f, 8.3f, 0.08f, 2.9f, 8.7f, 0.30f, 0.75f, 0.45f)

        // bicycle leaning on the wall
        w.mesh.box(1.0f, 0.15f, 8.4f, 1.2f, 0.9f, 9.0f, 0.20f, 0.22f, 0.26f)
        w.solid(1.0f, 0f, 8.4f, 1.2f, 0.9f, 9.0f)

        // ---- interactions (every floor, every apartment)
        w.interact(3.5f, 1.0f, 0.7f, "Выйти на улицу", InteractKind.EXIT_TO_STREET, 0, 0)
        val doorZ = apartmentDoorZones(nApt)
        for (f in 0 until floors) {
            for (a in 0 until nApt) {
                val zc = (doorZ[a * 2] + doorZ[a * 2 + 1]) * 0.5f
                val number = f * nApt + a + 1
                val rooms = roomCount(spec, f, a)
                w.interact(6.55f, f * FH + 1.1f, zc, "Квартира №$number · комн: $rooms", InteractKind.OPEN_APARTMENT, f, a)
            }
        }

        // ---- spawn
        if (fromStreet) {
            w.spawnX = 3.7f
            w.spawnY = 0f
            w.spawnZ = 3.2f
            w.spawnYaw = 3.14159f
        } else {
            w.spawnX = 6.0f
            w.spawnY = floorIndex * FH
            w.spawnZ = (doorZ[0] + doorZ[1]) * 0.5f
            w.spawnYaw = 1.5708f
        }
        return w
    }

    /** how many rooms the apartment (floor, apt) of this building will have */
    fun roomCount(spec: BuildingSpec, floor: Int, apt: Int): Int {
        val rng = Rng(spec.seed * 7919L + floor * 131L + apt * 17L)
        return 2 + rng.pick(2)
    }

    private fun apartmentDoorZones(nApt: Int): FloatArray {
        return if (nApt <= 2) {
            floatArrayOf(2.0f, 3.1f, 5.9f, 7.0f)
        } else {
            floatArrayOf(0.9f, 2.0f, 3.9f, 5.0f, 6.9f, 8.0f)
        }
    }

    private fun buildApartmentWall(
        w: World, spec: BuildingSpec, totalH: Float, nApt: Int,
        r: Float, g: Float, b: Float
    ) {
        val zones = apartmentDoorZones(nApt)
        // solid segments between the doors
        var prev = 0f
        for (i in 0 until nApt) {
            val d0 = zones[i * 2]
            val d1 = zones[i * 2 + 1]
            if (d0 > prev) {
                w.mesh.box(WW, 0f, prev, WW + 0.2f, totalH, d0, r, g, b)
            }
            // wall above the door leaf
            for (f in 0 until spec.floors) {
                val y = f * FH
                w.mesh.box(WW, y + 2.15f, d0, WW + 0.2f, y + FH, d1, r, g, b)
                // door leaf
                drawApartmentDoor(w, d0, d1, y, spec, f, i)
            }
            prev = d1
        }
        if (prev < WD) {
            w.mesh.box(WW, 0f, prev, WW + 0.2f, totalH, WD, r, g, b)
        }
        w.solid(WW - 0.02f, 0f, 0f, WW + 0.4f, totalH, WD)
        // skirting board along the right wall
        w.mesh.box(WW - 0.04f, 0f, 0f, WW - 0.01f, 0.12f, WD, 0.35f, 0.34f, 0.32f)
    }

    private fun drawApartmentDoor(
        w: World, d0: Float, d1: Float, y: Float, spec: BuildingSpec, f: Int, i: Int
    ) {
        // frame
        w.mesh.box(WW - 0.02f, y, d0, WW + 0.02f, y + 2.2f, d0 + 0.09f, 0.42f, 0.33f, 0.25f)
        w.mesh.box(WW - 0.02f, y, d1 - 0.09f, WW + 0.02f, y + 2.2f, d1, 0.42f, 0.33f, 0.25f)
        w.mesh.box(WW - 0.02f, y + 2.11f, d0, WW + 0.02f, y + 2.2f, d1, 0.42f, 0.33f, 0.25f)
        // leaf
        val kind = (spec.seed + f * 3 + i * 7) % 3L
        val dr = if (kind == 0L) 0.45f else if (kind == 1L) 0.55f else 0.34f
        val dg = if (kind == 0L) 0.40f else if (kind == 1L) 0.30f else 0.36f
        val db = if (kind == 0L) 0.28f else if (kind == 1L) 0.24f else 0.40f
        w.mesh.box(WW - 0.01f, y, d0 + 0.09f, WW + 0.0f, y + 2.11f, d1 - 0.09f, dr, dg, db)
        // handle
        w.mesh.glowBox(WW - 0.05f, y + 0.95f, d1 - 0.22f, WW - 0.02f, y + 1.2f, d1 - 0.15f, 0.85f, 0.78f, 0.45f)
    }

    // --------------------------------------------------------------- apartment

    private const val AW = 11.0f   // apartment width  (x)
    private const val AD = 9.0f    // apartment depth  (z)
    private const val AH = 2.75f   // room height

    fun apartment(spec: BuildingSpec, floorIndex: Int, aptIndex: Int): World {
        val seed = spec.seed * 7919L + floorIndex * 131L + aptIndex * 17L
        val rng = Rng(seed)
        val w = World()
        w.kind = WorldKind.APARTMENT
        w.ambient = 0.74f
        w.skyR = 0.12f
        w.skyG = 0.13f
        w.skyB = 0.15f
        w.fogStart = 60f
        w.fogEnd = 160f

        val nApt = spec.apartmentsPerFloor
        val number = floorIndex * nApt + aptIndex + 1
        val zoneCount = 2 + Rng(seed).pick(2)
        w.title = "Квартира №$number · ${zoneCount} комн."

        // structural slab + ceiling
        w.mesh.box(-0.25f, -0.3f, -0.25f, AW + 0.25f, 0f, AD + 0.25f, 0.40f, 0.38f, 0.36f)
        w.flat(-0.25f, -0.25f, AW + 0.25f, AD + 0.25f, 0f)
        w.tex.boxTex(-0.25f, AH, -0.25f, AW + 0.25f, AH + 0.3f, AD + 0.25f, 0.90f, 0.89f, 0.86f, TexLayer.CEILING, 0.4f)

        val hallZ = 2.1f
        val doorX0 = 1.1f
        val doorX1 = 2.1f

        // zone boundaries
        val edges = FloatArray(zoneCount + 1)
        edges[0] = 0f
        edges[zoneCount] = AW
        if (zoneCount == 2) {
            edges[1] = rng.range(4.8f, 6.2f)
        } else {
            edges[1] = rng.range(3.1f, 4.0f)
            edges[2] = rng.range(7.0f, 8.0f)
        }

        // room types
        val types = IntArray(zoneCount)
        for (i in 0 until zoneCount) types[i] = 0
        // 0 living, 1 bedroom, 2 kitchen, 3 bathroom, 4 kids
        if (zoneCount == 2) {
            types[0] = if (rng.chance(0.55f)) 2 else 3
            types[1] = if (rng.chance(0.5f)) 0 else 1
        } else {
            types[0] = if (rng.chance(0.6f)) 3 else 2
            types[1] = 0
            types[2] = if (rng.chance(0.55f)) 1 else 4
        }
        val wallBase = rng.range(0.80f, 0.90f)
        val wallBaseG = rng.range(0.78f, 0.88f)
        val wallBaseB = rng.range(0.72f, 0.84f)

        // ---------------- hallway (z 0..hallZ)
        val hallFloor = floatArrayOf(0.62f, 0.52f, 0.38f)
        w.tex.rectYTex(-0.2f, -0.2f, AW + 0.2f, hallZ, 0.012f, hallFloor[0] + 0.2f, hallFloor[1] + 0.2f, hallFloor[2] + 0.2f, TexLayer.PARQUET, 0.45f)

        // ---------------- front wall (z = -0.2 .. 0) with the entrance door
        w.tex.boxTex(-0.25f, 0f, -0.25f, doorX0, AH, 0f, wallBase, wallBaseG, wallBaseB, TexLayer.WALL_B, 0.45f)
        w.tex.boxTex(doorX1, 0f, -0.25f, AW + 0.25f, AH, 0f, wallBase, wallBaseG, wallBaseB, TexLayer.WALL_B, 0.45f)
        w.tex.boxTex(doorX0, 2.15f, -0.25f, doorX1, AH, 0f, wallBase, wallBaseG, wallBaseB, TexLayer.WALL_B, 0.45f)
        w.mesh.box(doorX0 - 0.1f, 0f, -0.06f, doorX1 + 0.1f, 2.2f, 0.03f, 0.46f, 0.36f, 0.26f)
        w.mesh.box(doorX0 + 0.02f, 0f, 0.02f, doorX1 - 0.02f, 2.12f, 0.06f, 0.55f, 0.42f, 0.30f)
        w.mesh.glowBox(doorX1 - 0.3f, 1.0f, 0.06f, doorX1 - 0.18f, 1.16f, 0.1f, 0.88f, 0.80f, 0.50f)
        w.solid(-0.5f, 0f, -0.5f, AW + 0.5f, AH, 0.02f)

        // side + back walls
        w.tex.boxTex(-0.25f, 0f, 0f, 0f, AH, AD, wallBase * 0.99f, wallBaseG * 0.99f, wallBaseB * 0.98f, TexLayer.WALL_C, 0.45f)
        w.solid(-0.5f, 0f, 0f, 0.02f, AH, AD)
        w.tex.boxTex(AW, 0f, 0f, AW + 0.25f, AH, AD, wallBase * 0.99f, wallBaseG * 0.99f, wallBaseB * 0.98f, TexLayer.WALL_C, 0.45f)
        w.solid(AW - 0.02f, 0f, 0f, AW + 0.5f, AH, AD)
        w.tex.boxTex(0f, 0f, AD, AW, AH, AD + 0.25f, wallBase, wallBaseG, wallBaseB, TexLayer.WALL_C, 0.45f)
        w.solid(0f, 0f, AD - 0.02f, AW, AH, AD + 0.5f)

        // ---------------- wall between hallway and rooms (z = hallZ .. hallZ+0.14)
        val wb0 = hallZ
        val wb1 = hallZ + 0.14f
        for (i in 0 until zoneCount) {
            val a = edges[i]
            val b = edges[i + 1]
            val mid = (a + b) * 0.5f
            val d0 = mid - 0.48f
            val d1 = mid + 0.48f
            if (d0 > a + 0.1f) {
                w.tex.boxTex(a, 0f, wb0, d0, AH, wb1, wallBase, wallBaseG, wallBaseB, TexLayer.WALL_C, 0.45f)
            }
            if (d1 < b - 0.1f) {
                w.tex.boxTex(d1, 0f, wb0, b, AH, wb1, wallBase, wallBaseG, wallBaseB, TexLayer.WALL_C, 0.45f)
            }
            w.tex.boxTex(d0, 2.15f, wb0, d1, AH, wb1, wallBase, wallBaseG, wallBaseB, TexLayer.WALL_C, 0.45f)
            // door frame
            w.mesh.box(d0 - 0.06f, 0f, wb0 - 0.02f, d0, 2.2f, wb1 + 0.02f, 0.62f, 0.52f, 0.40f)
            w.mesh.box(d1, 0f, wb0 - 0.02f, d1 + 0.06f, 2.2f, wb1 + 0.02f, 0.62f, 0.52f, 0.40f)
            w.solid(a, 0f, wb0, b, AH, wb1)
        }
        // vertical walls between the rooms
        for (i in 1 until zoneCount) {
            val x = edges[i]
            w.tex.boxTex(x - 0.07f, 0f, wb1, x + 0.07f, AH, AD, wallBase, wallBaseG, wallBaseB, TexLayer.WALL_C, 0.45f)
            w.solid(x - 0.07f, 0f, wb1, x + 0.07f, AH, AD)
        }
        // skirting in the hallway
        w.mesh.box(0f, 0f, 0.02f, AW, 0.11f, 0.06f, 0.40f, 0.34f, 0.28f)

        // ---------------- rooms
        for (i in 0 until zoneCount) {
            val a = edges[i]
            val b = edges[i + 1]
            val type = types[i]
            paintRoom(w, rng, a, b, wb1, AD, type, i)
        }

        // ---------------- hallway furniture
        hallwayProps(w, rng, doorX0, doorX1, AW, hallZ)

        // ---------------- interactions + spawn
        w.interact((doorX0 + doorX1) * 0.5f, 1.0f, 0.65f, "Выйти в подъезд", InteractKind.EXIT_TO_STAIRS, floorIndex, aptIndex)
        w.spawnX = (doorX0 + doorX1) * 0.5f
        w.spawnY = 0f
        w.spawnZ = 1.25f
        w.spawnYaw = 3.14159f
        w.hint = "Осмотрите квартиру и выйдите через входную дверь"
        return w
    }

    private fun hallwayProps(w: World, rng: Rng, doorX0: Float, doorX1: Float, aw: Float, hallZ: Float) {
        // shoe cabinet
        w.mesh.box(aw - 2.1f, 0f, 0.1f, aw - 0.35f, 0.85f, 0.55f, 0.52f, 0.42f, 0.32f)
        w.mesh.box(aw - 2.1f, 0.85f, 0.1f, aw - 0.35f, 0.92f, 0.58f, 0.64f, 0.54f, 0.42f)
        w.solid(aw - 2.1f, 0f, 0.1f, aw - 0.35f, 0.95f, 0.6f)
        // coat rack
        w.mesh.box(0.25f, 0f, 1.86f, 0.45f, 1.85f, 2.02f, 0.48f, 0.40f, 0.30f)
        w.mesh.box(0.2f, 1.85f, 1.82f, 0.5f, 1.92f, 2.06f, 0.36f, 0.30f, 0.24f)
        w.solid(0.2f, 0f, 1.8f, 0.5f, 1.9f, 2.08f)
        // coat
        w.mesh.box(0.18f, 1.2f, 1.88f, 0.48f, 1.86f, 2.0f, 0.28f, 0.34f, 0.46f)
        // mirror
        w.mesh.glowBox(aw - 0.02f, 1.15f, 1.2f, 0.0f, 2.0f, 1.7f, 0.72f, 0.78f, 0.82f)
        // rug
        w.mesh.rectY(doorX0, 0.35f, doorX1 + 0.8f, 1.5f, 0.02f, true, 0.34f, 0.30f, 0.34f)
        // ceiling lamp
        w.mesh.glowBox(aw * 0.5f - 0.3f, AH - 0.12f, hallZ * 0.5f - 0.3f, aw * 0.5f + 0.3f, AH, hallZ * 0.5f + 0.3f, 1.0f, 0.94f, 0.72f)
        if (rng.chance(0.5f)) {
            // umbrella stand
            w.mesh.box(0.55f, 0f, 0.12f, 0.85f, 0.5f, 0.4f, 0.30f, 0.28f, 0.26f)
            w.solid(0.55f, 0f, 0.12f, 0.85f, 0.5f, 0.4f)
        }
    }

    private val floorWood1 = floatArrayOf(0.58f, 0.42f, 0.27f)
    private val floorWood2 = floatArrayOf(0.68f, 0.51f, 0.34f)
    private val floorTile = floatArrayOf(0.78f, 0.78f, 0.75f)
    private val wallPaper1 = floatArrayOf(0.86f, 0.80f, 0.72f)
    private val wallPaper2 = floatArrayOf(0.76f, 0.79f, 0.74f)
    private val wallPaper3 = floatArrayOf(0.74f, 0.74f, 0.80f)

    private fun paintRoom(
        w: World, rng: Rng, x0: Float, x1: Float, z0: Float, z1: Float,
        type: Int, index: Int
    ) {
        val wood = rng.chance(0.5f)
        val fr: Float
        val fg: Float
        val fb: Float
        if (type == 2 || type == 3) {
            fr = floorTile[0]
            fg = floorTile[1]
            fb = floorTile[2]
        } else if (wood) {
            fr = floorWood1[0]
            fg = floorWood1[1]
            fb = floorWood1[2]
        } else {
            fr = floorWood2[0]
            fg = floorWood2[1]
            fb = floorWood2[2]
        }
        w.tex.rectYTex(x0 + 0.02f, z0, x1 - 0.02f, z1, 0.012f, fr * 1.35f, fg * 1.35f, fb * 1.35f, TexLayer.PARQUET, 0.45f)

        // wallpaper accent
        val paper = when (rng.pick(3)) {
            0 -> wallPaper1
            1 -> wallPaper2
            else -> wallPaper3
        }
        w.tex.rectYTex(x0, z0, x1, z1, AH - 0.015f, 0.94f, 0.93f, 0.90f, TexLayer.CEILING, 0.4f)
        // lower wall strip
        w.mesh.box(x0 + 0.01f, 0f, z0 + 0.01f, x1 - 0.01f, 0.03f, z0 + 0.02f, paper[0], paper[1], paper[2])

        // ceiling lamp
        val cx = (x0 + x1) * 0.5f
        val cz = (z0 + z1) * 0.5f
        w.mesh.glowBox(cx - 0.35f, AH - 0.16f, cz - 0.35f, cx + 0.35f, AH, cz + 0.35f, 1.0f, 0.95f, 0.76f)

        // windows on the back wall
        val winW = if (x1 - x0 > 3.4f) 1.9f else 1.4f
        windowZ(w, cx, winW, z1 - 0.02f)
        // windows on side walls for the outer rooms
        if (index == 0) windowX(w, cz, 1.5f, x0 + 0.02f, 1f)
        // (only the last room gets a side window on the right wall)

        when (type) {
            0 -> livingRoom(w, rng, x0, x1, z0, z1)
            1 -> bedroom(w, rng, x0, x1, z0, z1)
            2 -> kitchen(w, rng, x0, x1, z0, z1)
            3 -> bathroom(w, rng, x0, x1, z0, z1)
            else -> kidsRoom(w, rng, x0, x1, z0, z1)
        }
    }

    private fun windowZ(w: World, cx: Float, width: Float, z: Float) {
        val hw = width * 0.5f
        w.mesh.box(cx - hw - 0.1f, 0.85f, z - 0.16f, cx + hw + 0.1f, 0.96f, z + 0.05f, 0.90f, 0.90f, 0.88f)
        w.mesh.box(cx - hw - 0.1f, 2.15f, z - 0.16f, cx + hw + 0.1f, 2.25f, z + 0.05f, 0.90f, 0.90f, 0.88f)
        w.mesh.box(cx - hw - 0.1f, 0.9f, z - 0.14f, cx - hw, 2.2f, z + 0.04f, 0.90f, 0.90f, 0.88f)
        w.mesh.box(cx + hw, 0.9f, z - 0.14f, cx + hw + 0.1f, 2.2f, z + 0.04f, 0.90f, 0.90f, 0.88f)
        // glass: bright sky
        w.mesh.glowBox(cx - hw, 0.96f, z - 0.12f, cx + hw, 2.15f, z - 0.08f, 0.72f, 0.82f, 0.95f)
        // cross bar
        w.mesh.box(cx - hw, 1.5f, z - 0.14f, cx + hw, 1.56f, z - 0.06f, 0.90f, 0.90f, 0.88f)
        // curtains
        w.mesh.box(cx - hw - 0.45f, 0.95f, z - 0.3f, cx - hw - 0.1f, 2.2f, z - 0.12f, 0.72f, 0.66f, 0.60f)
        w.mesh.box(cx + hw + 0.1f, 0.95f, z - 0.3f, cx + hw + 0.45f, 2.2f, z - 0.12f, 0.72f, 0.66f, 0.60f)
    }

    private fun windowX(w: World, cz: Float, width: Float, x: Float, dir: Float) {
        val hw = width * 0.5f
        w.mesh.glowBox(x + 0.02f * dir, cz - hw, 0.96f, x + 0.06f * dir, cz + hw, 2.15f, 0.72f, 0.82f, 0.95f)
        w.mesh.box(x, cz - hw - 0.1f, 0.85f, x + 0.16f * dir, cz + hw + 0.1f, 0.96f, 0.90f, 0.90f, 0.88f)
        w.mesh.box(x, cz - hw - 0.1f, 2.15f, x + 0.16f * dir, cz + hw + 0.1f, 2.25f, 0.90f, 0.90f, 0.88f)
    }

    // ------------------------------------------------------------------ rooms

    private fun rug(w: World, x0: Float, z0: Float, x1: Float, z1: Float, r: Float, g: Float, b: Float) {
        w.mesh.rectY(x0, z0, x1, z1, 0.02f, true, r, g, b)
    }

    private fun livingRoom(w: World, rng: Rng, x0: Float, x1: Float, z0: Float, z1: Float) {
        val cx = (x0 + x1) * 0.5f
        // rug
        rug(w, cx - 1.6f, z0 + 2.3f, cx + 1.6f, z0 + 4.6f, 0.42f, 0.30f, 0.32f)
        // sofa against the left wall, facing +x
        var sx0 = x0 + 0.25f
        var sx1 = sx0 + 0.95f
        var sz0 = z0 + 2.4f
        var sz1 = sz0 + 2.2f
        if (rng.chance(0.5f)) {
            // sofa along the back part
            sx0 = cx - 1.1f
            sx1 = cx + 1.1f
            sz0 = z0 + 0.35f
            sz1 = sz0 + 0.95f
        }
        w.mesh.box(sx0, 0.15f, sz0, sx1, 0.45f, sz1, 0.34f, 0.36f, 0.42f)
        w.mesh.box(sx0, 0.45f, sz0, sx1, 0.9f, sz0 + 0.2f, 0.38f, 0.40f, 0.46f)
        w.mesh.box(sx0, 0.45f, sz0 + 0.2f, sx0 + 0.18f, 0.68f, sz1, 0.38f, 0.40f, 0.46f)
        w.mesh.box(sx1 - 0.18f, 0.45f, sz0 + 0.2f, sx1, 0.68f, sz1, 0.38f, 0.40f, 0.46f)
        w.mesh.box(sx0 + 0.18f, 0.45f, sz0 + 0.2f, sx1 - 0.18f, 0.56f, sz1 - 0.05f, 0.44f, 0.46f, 0.52f)
        w.solid(sx0, 0f, sz0, sx1, 0.9f, sz1)
        // cushions
        w.mesh.box(sx0 + 0.25f, 0.56f, sz0 + 0.3f, sx0 + 0.75f, 0.78f, sz0 + 0.7f, 0.62f, 0.32f, 0.30f)
        w.mesh.box(sx1 - 0.75f, 0.56f, sz0 + 0.3f, sx1 - 0.25f, 0.78f, sz0 + 0.7f, 0.30f, 0.42f, 0.52f)

        // coffee table
        val tx0 = cx - 0.6f
        val tx1 = cx + 0.6f
        val tz0 = z0 + 3.0f
        val tz1 = tz0 + 0.7f
        w.mesh.box(tx0, 0.38f, tz0, tx1, 0.45f, tz1, 0.50f, 0.36f, 0.24f)
        w.mesh.box(tx0 + 0.06f, 0f, tz0 + 0.06f, tx0 + 0.12f, 0.38f, tz0 + 0.12f, 0.36f, 0.26f, 0.18f)
        w.mesh.box(tx1 - 0.12f, 0f, tz1 - 0.12f, tx1 - 0.06f, 0.38f, tz1 - 0.06f, 0.36f, 0.26f, 0.18f)
        w.solid(tx0, 0f, tz0, tx1, 0.45f, tz1)

        // TV on the right wall
        w.mesh.box(x1 - 0.18f, 0.85f, z0 + 1.6f, x1 - 0.1f, 1.55f, z0 + 2.7f, 0.10f, 0.10f, 0.12f)
        w.mesh.glowBox(x1 - 0.2f, 0.9f, z0 + 1.66f, x1 - 0.18f, 1.5f, z0 + 2.64f, 0.35f, 0.42f, 0.50f)
        w.mesh.box(x1 - 0.6f, 0f, z0 + 1.5f, x1 - 0.1f, 0.45f, z0 + 2.8f, 0.34f, 0.28f, 0.22f)
        w.solid(x1 - 0.6f, 0f, z0 + 1.5f, x1 - 0.1f, 0.45f, z0 + 2.8f)
        // plant
        w.mesh.box(x0 + 0.2f, 0f, z1 - 0.9f, x0 + 0.65f, 0.5f, z1 - 0.45f, 0.55f, 0.32f, 0.22f)
        w.mesh.box(x0 + 0.15f, 0.5f, z1 - 0.95f, x0 + 0.7f, 1.35f, z1 - 0.4f, 0.22f, 0.44f, 0.24f)
        w.solid(x0 + 0.15f, 0f, z1 - 0.95f, x0 + 0.7f, 1.35f, z1 - 0.4f)
        // picture
        w.mesh.glowBox(x0 + 0.02f, 1.55f, z0 + 1.2f, x0 + 0.06f, 2.15f, z0 + 2.1f, 0.62f, 0.52f, 0.40f)
        // armchair
        w.mesh.box(x1 - 1.4f, 0.4f, z1 - 1.5f, x1 - 0.6f, 0.55f, z1 - 0.7f, 0.32f, 0.44f, 0.40f)
        w.mesh.box(x1 - 1.4f, 0.55f, z1 - 1.5f, x1 - 0.6f, 1.0f, z1 - 1.3f, 0.32f, 0.44f, 0.40f)
        w.solid(x1 - 1.4f, 0f, z1 - 1.5f, x1 - 0.6f, 1.0f, z1 - 0.7f)
    }

    private fun bedroom(w: World, rng: Rng, x0: Float, x1: Float, z0: Float, z1: Float) {
        // bed against the back wall
        val bw = 1.7f
        val cx = (x0 + x1) * 0.5f
        val bx0 = cx - bw * 0.5f
        val bx1 = cx + bw * 0.5f
        val bz0 = z1 - 2.15f
        val bz1 = z1 - 0.15f
        val cover = rng.pick(3)
        val cr = if (cover == 0) 0.72f else if (cover == 1) 0.36f else 0.50f
        val cg = if (cover == 0) 0.46f else if (cover == 1) 0.46f else 0.40f
        val cb = if (cover == 0) 0.42f else if (cover == 1) 0.60f else 0.34f
        w.mesh.box(bx0, 0f, bz0, bx1, 0.32f, bz1, 0.44f, 0.32f, 0.22f)
        w.mesh.box(bx0 + 0.05f, 0.32f, bz0 + 0.05f, bx1 - 0.05f, 0.52f, bz1 - 0.05f, 0.88f, 0.86f, 0.80f)
        // blanket
        w.mesh.box(bx0 + 0.03f, 0.52f, bz0 + 0.55f, bx1 - 0.03f, 0.62f, bz1 - 0.03f, cr, cg, cb)
        // pillows
        w.mesh.box(bx0 + 0.12f, 0.52f, bz0 + 0.1f, cx - 0.05f, 0.70f, bz0 + 0.5f, 0.92f, 0.90f, 0.86f)
        w.mesh.box(cx + 0.05f, 0.52f, bz0 + 0.1f, bx1 - 0.12f, 0.70f, bz0 + 0.5f, 0.92f, 0.90f, 0.86f)
        // headboard
        w.mesh.box(bx0 - 0.05f, 0f, bz0 - 0.12f, bx1 + 0.05f, 1.05f, bz0, 0.50f, 0.38f, 0.28f)
        w.solid(bx0 - 0.05f, 0f, bz0 - 0.12f, bx1 + 0.05f, 0.7f, bz1)
        // nightstand
        w.mesh.box(bx1 + 0.15f, 0f, bz0 + 0.2f, bx1 + 0.65f, 0.55f, bz0 + 0.7f, 0.48f, 0.36f, 0.26f)
        w.mesh.glowBox(bx1 + 0.3f, 0.55f, bz0 + 0.35f, bx1 + 0.5f, 0.75f, bz0 + 0.55f, 1.0f, 0.90f, 0.66f)
        w.solid(bx1 + 0.15f, 0f, bz0 + 0.2f, bx1 + 0.65f, 0.55f, bz0 + 0.7f)
        // wardrobe on the left wall
        w.mesh.box(x0 + 0.05f, 0f, z0 + 0.35f, x0 + 0.68f, 2.15f, z0 + 2.0f, 0.56f, 0.44f, 0.32f)
        w.mesh.box(x0 + 0.68f, 0.1f, z0 + 0.4f, x0 + 0.72f, 2.1f, z0 + 1.98f, 0.62f, 0.50f, 0.38f)
        w.solid(x0 + 0.05f, 0f, z0 + 0.35f, x0 + 0.72f, 2.15f, z0 + 2.0f)
        // rug
        rug(w, cx - 1.2f, z0 + 1.0f, cx + 1.2f, z0 + 2.6f, 0.40f, 0.34f, 0.30f)
    }

    private fun kitchen(w: World, rng: Rng, x0: Float, x1: Float, z0: Float, z1: Float) {
        val counterR = 0.78f
        val counterG = 0.74f
        val counterB = 0.66f
        // counter along the left wall
        w.mesh.box(x0 + 0.05f, 0f, z0 + 0.3f, x0 + 0.68f, 0.88f, z1 - 0.3f, counterR, counterG, counterB)
        w.mesh.box(x0 + 0.02f, 0.88f, z0 + 0.25f, x0 + 0.72f, 0.94f, z1 - 0.25f, 0.86f, 0.84f, 0.80f)
        w.solid(x0 + 0.02f, 0f, z0 + 0.25f, x0 + 0.72f, 0.94f, z1 - 0.25f)
        // upper cabinets
        w.mesh.box(x0 + 0.05f, 1.5f, z0 + 0.3f, x0 + 0.55f, 2.2f, z1 - 0.5f, 0.72f, 0.68f, 0.60f)
        // sink
        w.mesh.box(x0 + 0.12f, 0.86f, z0 + 0.9f, x0 + 0.62f, 0.96f, z0 + 1.5f, 0.72f, 0.74f, 0.76f)
        w.mesh.box(x0 + 0.18f, 0.9f, z0 + 0.96f, x0 + 0.56f, 0.95f, z0 + 1.44f, 0.55f, 0.58f, 0.60f)
        // stove
        w.mesh.box(x0 + 0.1f, 0.94f, z0 + 1.7f, x0 + 0.64f, 0.98f, z0 + 2.3f, 0.20f, 0.20f, 0.22f)
        for (i in 0 until 4) {
            val bx = x0 + 0.2f + (i % 2) * 0.22f
            val bz = z0 + 1.8f + (i / 2) * 0.3f
            w.mesh.box(bx, 0.98f, bz, bx + 0.14f, 1.0f, bz + 0.14f, 0.35f, 0.35f, 0.36f)
        }
        // fridge
        w.mesh.box(x1 - 0.75f, 0f, z0 + 0.3f, x1 - 0.15f, 1.85f, z0 + 0.9f, 0.86f, 0.87f, 0.88f)
        w.mesh.box(x1 - 0.72f, 1.2f, z0 + 0.86f, x1 - 0.18f, 1.24f, z0 + 0.92f, 0.60f, 0.62f, 0.64f)
        w.solid(x1 - 0.75f, 0f, z0 + 0.3f, x1 - 0.15f, 1.85f, z0 + 0.9f)
        // dining table + chairs
        val tc = (x0 + x1) * 0.5f + 0.25f
        val tz = z0 + 3.6f
        w.mesh.box(tc - 0.7f, 0.7f, tz - 0.45f, tc + 0.7f, 0.77f, tz + 0.45f, 0.56f, 0.42f, 0.28f)
        w.mesh.box(tc - 0.62f, 0f, tz - 0.37f, tc - 0.54f, 0.7f, tz - 0.29f, 0.42f, 0.30f, 0.20f)
        w.mesh.box(tc + 0.54f, 0f, tz + 0.29f, tc + 0.62f, 0.7f, tz + 0.37f, 0.42f, 0.30f, 0.20f)
        w.solid(tc - 0.7f, 0f, tz - 0.45f, tc + 0.7f, 0.77f, tz + 0.45f)
        chair(w, tc - 0.35f, tz - 0.75f, 1)
        chair(w, tc + 0.35f, tz + 0.75f, 3)
        chair(w, tc - 0.95f, tz + 0.2f, 0)
        // vase on the table
        w.mesh.box(tc - 0.08f, 0.77f, tz - 0.08f, tc + 0.08f, 0.98f, tz + 0.08f, 0.70f, 0.55f, 0.40f)
        if (rng.chance(0.5f)) {
            w.mesh.box(x1 - 1.2f, 0.02f, z1 - 1.4f, x1 - 0.4f, 0.06f, z1 - 0.6f, 0.48f, 0.42f, 0.40f)
        }
    }

    private fun chair(w: World, cx: Float, cz: Float, facing: Int) {
        val r = 0.22f
        w.mesh.box(cx - r, 0f, cz - r, cx + r, 0.05f, cz + r, 0.40f, 0.30f, 0.22f)
        w.mesh.box(cx - r + 0.03f, 0.42f, cz - r + 0.03f, cx + r - 0.03f, 0.47f, cz + r - 0.03f, 0.48f, 0.36f, 0.26f)
        // legs
        w.mesh.box(cx - r + 0.02f, 0.05f, cz - r + 0.02f, cx - r + 0.07f, 0.42f, cz - r + 0.07f, 0.34f, 0.25f, 0.18f)
        w.mesh.box(cx + r - 0.07f, 0.05f, cz - r + 0.02f, cx + r - 0.02f, 0.42f, cz - r + 0.07f, 0.34f, 0.25f, 0.18f)
        w.mesh.box(cx - r + 0.02f, 0.05f, cz + r - 0.07f, cx - r + 0.07f, 0.42f, cz + r - 0.02f, 0.34f, 0.25f, 0.18f)
        w.mesh.box(cx + r - 0.07f, 0.05f, cz + r - 0.07f, cx + r - 0.02f, 0.42f, cz + r - 0.02f, 0.34f, 0.25f, 0.18f)
        // back
        when (facing) {
            0 -> w.mesh.box(cx - r, 0.47f, cz - r, cx + r, 0.95f, cz - r + 0.06f, 0.46f, 0.34f, 0.24f)
            1 -> w.mesh.box(cx - r, 0.47f, cz + r - 0.06f, cx + r, 0.95f, cz + r, 0.46f, 0.34f, 0.24f)
            2 -> w.mesh.box(cx - r, 0.47f, cz - r, cx - r + 0.06f, 0.95f, cz + r, 0.46f, 0.34f, 0.24f)
            else -> w.mesh.box(cx + r - 0.06f, 0.47f, cz - r, cx + r, 0.95f, cz + r, 0.46f, 0.34f, 0.24f)
        }
        w.solid(cx - r, 0f, cz - r, cx + r, 0.5f, cz + r)
    }

    private fun bathroom(w: World, rng: Rng, x0: Float, x1: Float, z0: Float, z1: Float) {
        // tiled walls
        w.mesh.box(x0 + 0.02f, 0f, z0 + 0.02f, x1 - 0.02f, 1.6f, z0 + 0.05f, 0.80f, 0.84f, 0.86f)
        w.mesh.box(x0 + 0.02f, 0f, z0 + 0.02f, x0 + 0.05f, 1.6f, z1 - 0.02f, 0.80f, 0.84f, 0.86f)
        w.mesh.box(x1 - 0.05f, 0f, z0 + 0.02f, x1 - 0.02f, 1.6f, z1 - 0.02f, 0.80f, 0.84f, 0.86f)
        // bathtub on the left
        w.mesh.box(x0 + 0.1f, 0f, z0 + 0.3f, x0 + 0.9f, 0.55f, z1 - 1.3f, 0.92f, 0.93f, 0.94f)
        w.mesh.box(x0 + 0.22f, 0.42f, z0 + 0.45f, x0 + 0.78f, 0.56f, z1 - 1.45f, 0.66f, 0.76f, 0.82f)
        w.solid(x0 + 0.1f, 0f, z0 + 0.3f, x0 + 0.9f, 0.55f, z1 - 1.3f)
        // shower head
        w.mesh.box(x0 + 0.15f, 1.9f, z0 + 0.5f, x0 + 0.22f, 2.15f, z0 + 0.57f, 0.60f, 0.62f, 0.64f)
        // toilet on the right
        w.mesh.box(x1 - 0.85f, 0f, z1 - 1.3f, x1 - 0.25f, 0.42f, z1 - 0.75f, 0.94f, 0.95f, 0.95f)
        w.mesh.box(x1 - 0.85f, 0.42f, z1 - 1.35f, x1 - 0.25f, 0.85f, z1 - 1.15f, 0.92f, 0.93f, 0.93f)
        w.solid(x1 - 0.85f, 0f, z1 - 1.35f, x1 - 0.25f, 0.85f, z1 - 0.75f)
        // sink
        w.mesh.box(x1 - 0.75f, 0.75f, z0 + 0.2f, x1 - 0.2f, 0.88f, z0 + 0.7f, 0.94f, 0.95f, 0.95f)
        w.mesh.box(x1 - 0.45f, 0.88f, z0 + 0.3f, x1 - 0.35f, 1.0f, z0 + 0.4f, 0.70f, 0.72f, 0.74f)
        w.mesh.glowBox(x1 - 0.06f, 1.15f, z0 + 0.2f, x1 - 0.03f, 1.95f, z0 + 0.8f, 0.80f, 0.86f, 0.90f)
        // washing machine
        w.mesh.box(x0 + 0.15f, 0f, z1 - 1.1f, x0 + 0.85f, 0.85f, z1 - 0.35f, 0.90f, 0.90f, 0.90f)
        w.mesh.glowBox(x0 + 0.3f, 0.35f, z1 - 1.12f, x0 + 0.7f, 0.7f, z1 - 1.08f, 0.45f, 0.50f, 0.55f)
        w.solid(x0 + 0.15f, 0f, z1 - 1.1f, x0 + 0.85f, 0.85f, z1 - 0.35f)
        // rug
        rug(w, (x0 + x1) * 0.5f - 0.6f, (z0 + z1) * 0.5f - 0.3f, (x0 + x1) * 0.5f + 0.6f, (z0 + z1) * 0.5f + 0.5f, 0.40f, 0.48f, 0.54f)
        if (rng.chance(0.5f)) {
            w.mesh.box(x0 + 0.3f, 0.02f, z0 + 0.3f, x0 + 0.9f, 0.9f, z0 + 0.9f, 0.86f, 0.87f, 0.86f)
        }
    }

    private fun kidsRoom(w: World, rng: Rng, x0: Float, x1: Float, z0: Float, z1: Float) {
        // bed
        w.mesh.box(x0 + 0.2f, 0f, z1 - 1.9f, x0 + 1.1f, 0.3f, z1 - 0.2f, 0.42f, 0.34f, 0.26f)
        w.mesh.box(x0 + 0.25f, 0.3f, z1 - 1.85f, x0 + 1.05f, 0.46f, z1 - 0.25f, 0.86f, 0.84f, 0.80f)
        w.mesh.box(x0 + 0.25f, 0.46f, z1 - 1.3f, x0 + 1.05f, 0.54f, z1 - 0.25f, 0.32f, 0.48f, 0.66f)
        w.mesh.box(x0 + 0.3f, 0.46f, z1 - 1.8f, x0 + 1.0f, 0.6f, z1 - 1.45f, 0.90f, 0.88f, 0.84f)
        w.solid(x0 + 0.2f, 0f, z1 - 1.9f, x0 + 1.1f, 0.5f, z1 - 0.2f)
        // desk + chair
        w.mesh.box(x1 - 1.6f, 0.7f, z0 + 0.3f, x1 - 0.3f, 0.76f, z0 + 0.95f, 0.60f, 0.44f, 0.28f)
        w.mesh.box(x1 - 1.55f, 0f, z0 + 0.35f, x1 - 1.45f, 0.7f, z0 + 0.45f, 0.45f, 0.32f, 0.20f)
        w.mesh.box(x1 - 0.45f, 0f, z0 + 0.8f, x1 - 0.35f, 0.7f, z0 + 0.9f, 0.45f, 0.32f, 0.20f)
        w.solid(x1 - 1.6f, 0f, z0 + 0.3f, x1 - 0.3f, 0.76f, z0 + 0.95f)
        chair(w, x1 - 0.95f, z0 + 1.35f, 1)
        // toy box
        w.mesh.box(x1 - 1.3f, 0f, z1 - 0.9f, x1 - 0.4f, 0.45f, z1 - 0.2f, 0.70f, 0.40f, 0.30f)
        w.solid(x1 - 1.3f, 0f, z1 - 0.9f, x1 - 0.4f, 0.45f, z1 - 0.2f)
        // poster
        w.mesh.glowBox(x1 - 0.06f, 1.3f, z0 + 1.6f, x1 - 0.02f, 2.1f, z0 + 2.4f, 0.40f, 0.62f, 0.72f)
        // rug
        rug(w, (x0 + x1) * 0.5f - 0.9f, (z0 + z1) * 0.5f - 0.6f, (x0 + x1) * 0.5f + 0.9f, (z0 + z1) * 0.5f + 0.8f, 0.52f, 0.44f, 0.62f)
        if (rng.chance(0.6f)) {
            // shelf with books
            w.mesh.box(x0 + 0.1f, 1.0f, z0 + 0.3f, x0 + 0.45f, 1.9f, z0 + 1.6f, 0.56f, 0.44f, 0.32f)
            w.solid(x0 + 0.1f, 0f, z0 + 0.3f, x0 + 0.45f, 1.9f, z0 + 1.6f)
        }
    }
}
