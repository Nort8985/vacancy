package com.nort8985.citygen

class Game(startSeed: Long) {
    var seed: Long = startSeed
        private set
    var city: City = CityGen.generate(startSeed)
        private set
    var world: World = city.world
        private set
    val player = Player()
    var needsUpload = true

    var location = WorldKind.STREET
        private set
    var building: BuildingSpec? = null
        private set
    var floorIndex = 0
        private set
    var aptIndex = 0
        private set

    var near: Interactable? = null
        private set
    var message = ""
    var messageTimer = 0f
    var hintTimer = 8f
    var totalTime = 0f
    var showHud = true

    init {
        player.spawnIn(world)
    }

    fun newCity(newSeed: Long) {
        seed = newSeed
        city = CityGen.generate(newSeed)
        building = null
        location = WorldKind.STREET
        setWorld(city.world)
        toast("Новый город сгенерирован")
    }

    private fun setWorld(w: World) {
        world = w
        player.spawnIn(w)
        player.placeAt(w, player.x, player.z)
        needsUpload = true
        near = null
        hintTimer = 4f
    }

    fun toast(text: String) {
        message = text
        messageTimer = 3.2f
    }

    fun enterBuilding(b: BuildingSpec) {
        building = b
        floorIndex = 0
        location = WorldKind.STAIRS
        setWorld(InteriorGen.stairwell(b, 0, true))
        toast("Подъезд ${b.id + 1} · ${b.floors} этажей")
    }

    fun enterApartment(floor: Int, apt: Int) {
        val b = building ?: return
        floorIndex = floor
        aptIndex = apt
        location = WorldKind.APARTMENT
        val w = InteriorGen.apartment(b, floor, apt)
        setWorld(w)
        toast(w.title)
    }

    fun exitToStairs() {
        val b = building ?: return
        location = WorldKind.STAIRS
        setWorld(InteriorGen.stairwell(b, floorIndex, false))
        toast("Подъезд · ${floorIndex + 1} этаж")
    }

    fun exitToStreet() {
        val b = building
        location = WorldKind.STREET
        setWorld(city.world)
        if (b != null) {
            // step out of the door and face away from it
            var sx = b.doorFrontX()
            var sz = b.doorFrontZ()
            if (b.doorSide == 0) { sz -= 1.8f; player.yaw = 3.14159f }
            if (b.doorSide == 2) { sz += 1.8f; player.yaw = 0f }
            if (b.doorSide == 1) { sx += 1.8f; player.yaw = 1.5708f }
            if (b.doorSide == 3) { sx -= 1.8f; player.yaw = -1.5708f }
            player.placeAt(world, sx, sz)
            player.y = 0.2f
        }
        toast("Улица")
    }

    fun interact() {
        val target = near ?: return
        when (target.kind) {
            InteractKind.ENTER_BUILDING -> {
                val b = city.buildings.getOrNull(target.a)
                if (b != null) enterBuilding(b)
            }
            InteractKind.OPEN_APARTMENT -> enterApartment(target.a, target.b)
            InteractKind.EXIT_TO_STREET -> exitToStreet()
            InteractKind.EXIT_TO_STAIRS -> exitToStairs()
        }
    }

    /** returns true when the back button was handled */
    fun onBack(): Boolean {
        if (location == WorldKind.APARTMENT) {
            exitToStairs()
            return true
        }
        if (location == WorldKind.STAIRS) {
            if (floorIndex > 0) {
                floorIndex = 0
                val b = building ?: return true
                setWorld(InteriorGen.stairwell(b, 0, false))
                return true
            }
            exitToStreet()
            return true
        }
        return false
    }

    fun update(dt: Float, input: Input) {
        // look
        val sens = 0.0032f
        player.yaw -= input.lookDX * sens
        player.pitch -= input.lookDY * sens
        if (player.pitch > 1.35f) player.pitch = 1.35f
        if (player.pitch < -1.35f) player.pitch = -1.35f
        if (player.yaw > 6.2831853f) player.yaw -= 6.2831853f
        if (player.yaw < 0f) player.yaw += 6.2831853f

        player.update(world, dt, input.moveX, input.moveZ)
        near = player.findInteractable(world)

        if (input.actionTapped) {
            input.actionTapped = false
            interact()
        }
        if (input.newCityTapped) {
            input.newCityTapped = false
            newCity(seed + 1L)
        }

        totalTime += dt
        if (messageTimer > 0f) messageTimer -= dt
        if (hintTimer > 0f) hintTimer -= dt

        // keep the player inside the world bounds (safety net)
        if (location != WorldKind.STREET) {
            if (player.y < -20f) {
                exitToStreet()
            }
        }
    }
}
