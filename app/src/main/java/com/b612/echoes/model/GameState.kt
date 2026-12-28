package com.b612.echoes.model

import com.b612.echoes.physics.Attitude
import com.b612.echoes.physics.SurfaceAtlas
import com.b612.echoes.physics.Vec

/**
 * The tractor beam connects the surface directly to the pilot seat.
 */
enum class GamePhase {
    ON_FOOT_SURFACE, BOARDING_BEAM, COCKPIT_FLIGHT, LANDED_IDLE, DISEMBARKING
}

enum class FlightSubMode(val readout: String) {
    MANUAL("手动驾驶"),
    MATCHING_VELOCITY("匹配速度"),
    AUTO_DEPART("自动升空脱离"),
    AUTOPILOT_ALIGN("第1阶段 · 校准飞行轨道"),
    AUTOPILOT_ACCEL("第2阶段 · 加速冲向目的地"),
    AUTOPILOT_BRAKE("第3阶段 · 发射反推火箭"),
    AUTOPILOT_COMPLETE("自动驾驶完成"),
    AUTO_LANDING("自动对准着陆"),
    FINALE_VOYAGE("星海合鸣 · 终章巡礼"),
    LANDING_ASSIST("降落模式");

    val automatic get() = this in AUTO_DEPART..FINALE_VOYAGE
}

data class Ship(
    val position: Vec,
    val velocity: Vec,
    val orientation: Attitude = Attitude(),
    val angularVelocity: Vec = Vec.ZERO,
)

/**
 * Player body pose expressed in the ship's local frame (eye origin is (0, 0, 0) when seated).
 * Head tracking remains independent at all times.
 */
data class PlayerRig(
    val localPosition: Vec = Vec.ZERO,
    val localYaw: Double = 0.0,
    val hatchOpen: Double = 0.0,
    val transition: Double = 0.0,
    val transitionFrom: Vec = Vec.ZERO,
    val transitionFromYaw: Double = 0.0,
    val surfaceBasis: Attitude = Attitude(),
    val jumpHeight: Double = 0.0,
    val verticalSpeed: Double = 0.0,
    val turnLatched: Boolean = false,
    val turnCooldown: Double = 0.0,
    val blinkStart: Double = -1.0,
    val blinkDestination: Vec? = null,
) {
    val localOrientation get() = surfaceBasis * Attitude.axisAngle(Vec.UP, localYaw)
}

data class ExplorationSettings(
    val smoothMovement: Boolean = true,
    val snapTurn: Boolean = false,
    val mixedReality: Boolean = false,
)

data class ShipSystems(
    val headlightsOn: Boolean = false,
    val velocityMatched: Boolean = false,
    val braking: Boolean = false,
    val mode: FlightSubMode = FlightSubMode.MANUAL,
    val lockedBodyId: String? = null,
    val modeSince: Double = 0.0,
    val thrust: Vec = Vec.ZERO,
    val notice: String? = null,
    val noticeUntil: Double = 0.0,
    val impactTime: Double = -1.0,
    val impactSpeed: Double = 0.0,
    val autoLand: Boolean = false,
    val pendingCruiseBodyId: String? = null,
    val pendingFinaleVoyage: Boolean = false,
) {
    fun announce(text: String, time: Double) = copy(notice = text, noticeUntil = time + 2.0)
    fun idle() = ShipSystems(headlightsOn = headlightsOn)
}

data class GameState(
    val time: Double,
    val bodies: List<OrbitState>,
    val ship: Ship,
    val phase: GamePhase,
    val player: PlayerRig = PlayerRig(),
    val systems: ShipSystems = ShipSystems(),
    val landedBodyId: String? = SolarSystemConfig.home.id,
    val landedOffset: Vec = Vec.ZERO,
    val landedRotation: Attitude = Attitude(),
    val settings: ExplorationSettings = ExplorationSettings(),
    val terrain: SurfaceAtlas = SurfaceAtlas.SPHERES,
    val journal: Journal = Journal(),
    val demo: Boolean = false,
) {
    val onHomePad get() = landedBodyId == SolarSystemConfig.home.id && landedOffset == Vec.ZERO
    val landedBody get() = bodies.firstOrNull { it.body.id == landedBodyId }?.body

    /** World-space position of the player's body reference eye. */
    val eyeWorldPosition: Vec
        get() = ship.position + ship.orientation.rotate(player.localPosition)

    /** World-space orientation of the player's body frame (excluding live HMD head offset). */
    val eyeWorldOrientation: Attitude
        get() = ship.orientation * player.localOrientation
}
