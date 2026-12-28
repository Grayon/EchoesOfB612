package com.b612.echoes.model

import com.b612.echoes.input.FlightInputState
import com.b612.echoes.model.SolarSystemConfig as Solar
import com.b612.echoes.physics.SurfaceGeometry
import com.b612.echoes.physics.Vec

enum class StoryPhase { EXPLORING, FINALE_SYMPHONY, FREE_ROAM }

/** Anchors are in the same glTF coordinates as the exported props, before orbit and spin. */
data class Signal(
    val body: Body,
    val title: String,
    val landmark: String,
    val note: String,
    val anchor: Vec,
    val color: Int,
    val instrument: String = "",
    val prelude: String = "",
    val story: String = "",
) {
    val id get() = body.id
    val hidden get() = !body.lockable
    fun worldPoint(orbit: OrbitState, time: Double) =
        orbit.center + SurfaceGeometry.rotation(body, time).rotate(anchor * body.radius)
}

data class Journal(
    val discovered: Set<String> = emptySet(),
    val phase: StoryPhase = StoryPhase.EXPLORING,
    val concertStart: Double = -1.0,
    val latest: String? = null,
    val acquiredAt: Double = -10.0,
) {
    val count = Signals.primary.count { it.id in discovered }
    val complete get() = count == Signals.primary.size
    val playing get() = phase != StoryPhase.EXPLORING
    fun recent(time: Double): Signal? = if (time - acquiredAt < 4.0) Signals.byId[latest] else null
}

object Signals {
    const val DURATION = 25.0
    const val STATION_ON_FOOT_REACH = 3.8
    const val PLANET_ON_FOOT_REACH = 5.2
    const val CLOSING_LINE = "夜晚，当你仰望星空，\n既然我住在其中一颗上，\n对你来说，就好像所有的星星都在笑。"

    val primary = listOf(
        Signal(
            body = Solar.home,
            title = "启航星火",
            landmark = "泊位罗盘",
            note = "发动机重新轰鸣的那一刻，沙漠的风又吹向了群星。",
            anchor = Vec(2.10 / Solar.home.radius, 1.0 + 1.375 / Solar.home.radius, -0.35 / Solar.home.radius),
            color = 0xffc481,
            instrument = "中提琴与弱音小提琴三重奏",
            prelude = "生锈的黄铜罗盘还在沙丘风中轻颤，指针始终朝向群星深处。触碰共鸣晶体，唤醒第一缕归航的弦声。",
            story = "多年前修好飞机的那片撒哈拉沙丘，如今停着你亲手铆接的沙漠号。老罗盘底盘还留着机油与细沙——当温润的弦乐三重奏缓缓拉响，沙漠夜晚的风似乎又一次吹过了那位金发小客人的围巾。",
        ),
        Signal(
            body = Solar.rose,
            title = "玫瑰星露",
            landmark = "玻璃罩玫瑰",
            note = "有些花朵之所以独一无二，只因为有人曾为她耗费过时间。",
            anchor = Vec(0.0, 1.075, 0.0),
            color = 0xff8979,
            instrument = "八音盒、钟琴与低八度钢琴",
            prelude = "三座矮火山仍在轻吐温热的白烟，玻璃罩里的红玫瑰正等待一双愿意停下脚步的眼睛。",
            story = "微裂的水晶罩里，骄傲而脆弱的红玫瑰依然仰着头，一旁的青铜小铲静静靠在干石围墙边。晶莹的八音盒与钟琴落下第一颗音符时，你忽然明白，驯养与牵挂早已把这颗赤陶小星变成宇宙独一无二的坐标。",
        ),
        Signal(
            body = Solar.twilight,
            title = "黄昏灯芯",
            landmark = "山巅路灯",
            note = "忠于一盏灯的人，其实一直在替整片宇宙守夜。",
            anchor = Vec(-.02, 1.098, .06),
            color = 0xffbe56,
            instrument = "复古双簧片口琴",
            prelude = "在这颗飞速自转的微星上，白昼与星夜每隔片刻便交替更迭。山巅那盏琥珀路灯仍孤单亮着。",
            story = "铸铁灯柱在迅速流转的暮色中投下长影，仿佛一分钟前才刚刚有人叹着气点亮它。柔和带气的双簧片口琴在旋律空隙里轻轻应答——世上最温柔的固执，莫过于在无人经过的角落替整片宇宙守夜。",
        ),
        Signal(
            body = Solar.ring,
            title = "星尘韵律",
            landmark = "黄铜星秤",
            note = "星星不属于任何账本，它们只属于仰望夜空的人。",
            anchor = Vec(-.058, 1.01, -.029),
            color = 0xffdea3,
            instrument = "星辉竖琴分散和弦",
            prelude = "高速旋转的碎星环在头顶洒下金色星屑，地表的巨型黄铜星秤正微微摇晃，却怎么也称不出星光的重量。",
            story = "账本上曾写满密密麻麻的数字，黄铜砝码却被宇宙尘埃覆上一层温柔的旧光。当竖琴的分解和弦如银河水波般扫过耳畔，那些曾被锁进抽屉的星星终于重新属于每一个仰望夜空的人。",
        ),
        Signal(
            body = Solar.well,
            title = "狐狸星铃",
            landmark = "水镜留声机",
            note = "沙漠之所以美丽，是因为它在某个角落里藏着一口井。",
            anchor = Vec(-.193197, .859142, .124095),
            color = 0xa1e0cc,
            instrument = "尼龙弦原声吉他",
            prelude = "金色麦浪在微风里轻轻起伏，石砌古井深处倒映着星光与一只安静守候的小狐狸。",
            story = "拨开麦田尽头的沙砾，水镜般澄澈的井底传来温暖的尼龙弦吉他拨弦。小狐狸曾说，真正重要的东西用眼睛是看不见的——风吹过金色麦穗的颜色，井水映出的星光，都藏在这段缓缓流淌的指弹旋律里。",
        ),
        Signal(
            body = Solar.ridge,
            title = "远航坐标",
            landmark = "青铜浑天仪",
            note = "所有永恒的地图，最终都指向那片会笑的星空。",
            anchor = Vec(-.159667, .971226, .051251),
            color = 0x99d6ff,
            instrument = "低音独奏大提琴",
            prelude = "苍蓝岩脊的最高处矗立着古老的青铜浑天仪，它的主指针越过群山，沉静地指向某片未知的暗影。",
            story = "地理学家写下永恒的山海，却从未亲自走过任何一片沙漠。浑厚的大提琴在冰蓝高脊间回荡，托起整座星系的低音骨架——而浑天仪背光延伸的指针，正悄悄暗示着星系边缘一处藏在阴影里的秘密。",
        ),
    )
    val station = Signal(
        body = Solar.station,
        title = "第 44 次日落",
        landmark = "露台留声机",
        note = "把椅子挪近一点，今天的日落还能再听一次。",
        anchor = Vec(.230, .153, -.075),
        color = 0xff9b52,
        instrument = "黄铜留声机 · 星海六轨全合奏",
        prelude = "紧贴炙热日冕旋转的木质露台上，翻滚的烈日几乎填满整片视野，一把孤单的木椅正对着永恒的落日。",
        story = "你顶着强太阳磁场亲手稳住切向速度，停靠在这座星图上未曾标注的小站。留声机唱针落下，六颗星球的旋律在金色日冕前汇聚成完整的交响——只要把木椅再轻轻挪近几步，今天便还能再听一次日落。",
    )
    val shadow = Signal(
        body = Solar.shadow,
        title = "星海里的围巾",
        landmark = "金色围巾",
        note = "黑暗里有一小截金色，在替远行的人指路。",
        anchor = Vec(.062, .742, .026),
        color = 0x93c9ff,
        instrument = "深空短波电台与空灵星铃",
        prelude = "藏在苍蓝外星本影里的黑色小行星寂静无声，直到飞船大灯照亮那一抹在暗夜中随风轻舞的金色。",
        story = "在没有阳光抵达的本影深处，蓝星草微微发光，旧短波电台断断续续地发着空灵的星铃。那一小截金色围巾仍在星风中轻轻招手，提醒每一位独自穿行深空的旅人：黑暗尽头，一直有人在等你抬头。",
    )
    val all = primary + station + shadow
    val byId = all.associateBy { it.id }

    private val questClues = mapOf(
        Solar.home.id to "返回撒哈拉母星（SAHARA，金黄沙丘与木质泊位），在泊位旁寻找「泊位罗盘」。",
        Solar.rose.id to "起飞锁定赤陶红色的 B-612 玫瑰星（B-612，内圈暖红小星），登顶寻找「玻璃罩玫瑰」。",
        Solar.twilight.id to "前往飞速自转的 329 号点灯人星（AST-329，近太阳内轨的蓝紫微星），寻找山巅「山巅路灯」。",
        Solar.ring.id to "飞向被金色碎星环环绕的 328 号商星（RING-04，中远轨道带光环），寻找「黄铜星秤」。",
        Solar.well.id to "驶向金黄麦田覆盖的麦田与深井星（WELL-05，中轨暖金星球），探访古井旁的「水镜留声机」。",
        Solar.ridge.id to "远航至星系最外侧的苍蓝观测外星（RIDGE-06，外轨冰蓝高脊），攀登寻找「青铜浑天仪」。",
    )

    fun nextQuestHint(journal: Journal, currentId: String): String {
        if (journal.complete) {
            if (journal.phase == StoryPhase.EXPLORING) {
                return "六段星辰旋律已全部集齐！返回沙漠号飞船，驶向中心巨阳或在面板开启「星海合鸣」唤醒整片夜空。"
            }
            val missingStation = Solar.station.id !in journal.discovered
            val missingShadow = Solar.shadow.id !in journal.discovered
            return when {
                missingStation && missingShadow ->
                    "星海合奏已奏响。自由漫游中，不妨贴近太阳日冕寻找隐秘小站，或打开大灯探访苍蓝星背后的暗影区。"
                missingStation ->
                    "传说在灼热的太阳日冕边缘，藏着一座能看四十四次日落的木质小站，唯有纯手动航行方可抵达。"
                missingShadow ->
                    "苍蓝外星的青铜浑天仪指向背光阴影深处——驶入本影并打开飞船大灯，或许会遇见一抹金色。"
                else -> "八处星辰与隐秘回响已全部收录，整片星海正为你自由合奏。"
            }
        }
        val startIndex = primary.indexOfFirst { it.id == currentId }
        val total = primary.size
        for (offset in 1..total) {
            val candidate = primary[(startIndex + offset + total) % total]
            if (candidate.id != currentId && candidate.id !in journal.discovered) {
                return questClues[candidate.id] ?: "起飞前往 ${candidate.body.displayName} 寻找「${candidate.landmark}」。"
            }
        }
        val fallback = primary.firstOrNull { it.id !in journal.discovered }
        return fallback?.let { questClues[it.id] }
            ?: "返回沙漠号飞船，驶向中心巨阳开启「星海合鸣」。"
    }

    data class Reading(
        val signal: Signal, val toLandmark: Vec, val canReceive: Boolean, val onFoot: Boolean,
    ) {
        val distance get() = toLandmark.length
    }

    /** No remote scanning for the two secrets. Each requires leaving the ship and
     * explicitly resonating with the prop. In orbit a slow pilot may instead send a beam. */
    fun reading(state: GameState): Reading? {
        val walking = state.phase == GamePhase.ON_FOOT_SURFACE
        val flying = state.phase == GamePhase.COCKPIT_FLIGHT
        if (!walking && !flying && state.phase != GamePhase.LANDED_IDLE) return null
        val orbit = if (flying) state.bodies.firstOrNull { orbit ->
            orbit.body.lockable && state.ship.position.distanceTo(orbit.center) <= orbit.body.radius + 48.0
        } else state.bodies.firstOrNull { it.body.id == state.landedBodyId }
        orbit ?: return null
        val signal = byId[orbit.body.id] ?: return null
        val delta = signal.worldPoint(orbit, state.time) - state.eyeWorldPosition
        if (signal.hidden && !walking) return null
        val reach = if (signal == station) STATION_ON_FOOT_REACH else PLANET_ON_FOOT_REACH
        val available = when {
            walking -> delta.length <= reach
            flying -> {
                val relative = state.ship.velocity - orbit.velocity
                val ground = SurfaceGeometry.velocity(orbit, state.ship.position - orbit.center)
                minOf(relative.length, (state.ship.velocity - ground).length) < 5.0
            }
            else -> true
        }
        return Reading(signal, delta, available, walking)
    }

    fun advance(state: GameState, input: FlightInputState): GameState {
        val previous = state.journal
        var journal = previous
        var systems = state.systems
        if (systems.notice != null && systems.noticeUntil <= state.time) systems = systems.copy(notice = null)
        val walking = state.phase == GamePhase.ON_FOOT_SURFACE
        val triggerCollect = input.collect || (walking && input.interact)
        if (triggerCollect) {
            val reading = reading(state)
            if (reading != null && reading.canReceive && reading.signal.id !in journal.discovered) {
                val id = reading.signal.id
                journal = journal.copy(discovered = journal.discovered + id, latest = id, acquiredAt = state.time)
            } else if (input.collect) {
                val text = when {
                    reading == null -> "请在主星附近悬停"
                    reading.signal.id in journal.discovered -> "已收入信号画册"
                    walking -> "请靠近信标"
                    else -> "请先匹配速度"
                }
                systems = systems.announce(text, state.time)
            }
        }
        val nearSun = state.phase == GamePhase.COCKPIT_FLIGHT && state.ship.position.length < 290.0
        if (journal.phase == StoryPhase.EXPLORING && journal.complete && (input.finale || nearSun)) {
            journal = journal.copy(phase = StoryPhase.FINALE_SYMPHONY, concertStart = state.time)
        } else if (input.finale && !journal.complete) {
            systems = systems.announce("星辰旋律 ${journal.count}/6", state.time)
        } else if (journal.phase == StoryPhase.FINALE_SYMPHONY && state.time - journal.concertStart >= DURATION) {
            journal = journal.copy(phase = StoryPhase.FREE_ROAM)
        }
        return if (journal === previous && systems === state.systems) state
            else state.copy(journal = journal, systems = systems)
    }
}
