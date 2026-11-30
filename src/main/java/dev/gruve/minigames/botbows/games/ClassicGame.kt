package dev.gruve.minigames.botbows.games

import dev.gruve.minigames.Main
import dev.gruve.minigames.botbows.Settings
import dev.gruve.minigames.botbows.team.BotBowsTeam
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.scheduler.BukkitRunnable
import org.bukkit.scheduler.BukkitTask
import org.bukkit.util.Vector

class ClassicGame(settings: Settings) : BotBowsGame(settings) {

    override fun postGame(winningTeam: BotBowsTeam?) {
        super.postGame(winningTeam) //TODO make it onGameEnd instead like the rest, ofc also onRound/GameStar
        spinningLightTask.cancel()
        spinningLightTask2.cancel()
    }

    var spinningLightTask: BukkitTask = SpinningLight().runTaskTimer(Main.plugin, 0, 1)
    var spinningLightTask2: BukkitTask = SpinningLight().runTaskTimer(Main.plugin, 12, 1)

    companion object {
        val LIGHT_SPIRAL_LOC = Location(Main.WORLD, -238.0, 15.0, -168.0)
    }

    private class SpinningLight : BukkitRunnable() {
        var ticks = 0
        var dir = Vector(0, 0, 0)
        var currentLoc = LIGHT_SPIRAL_LOC.clone()
        override fun run() {
            ticks++
            if (ticks % 3 == 0) {
                val part = ticks / 3

                val dirX = if (part % 4 == 0) 0 else if (part % 8 < 4) -1 else 1     //         -1, -1, -1, 0, 1, 1, 1, 0
                val dirY = if (part % 4 == 2) 0 else if ((part+2) % 8 < 4) -1 else 1 // -1, -1, -1,  0,  1, 1, 1, 0
                dir = Vector(dirX, 0, dirY)
            }
            val replacementMaterial = if (currentLoc.x > -243) Material.BLUE_WOOL else Material.RED_WOOL
            currentLoc.block.type = replacementMaterial
            currentLoc.add(dir)

            val lightMaterial = if (currentLoc.x > -243) Material.SEA_LANTERN else Material.OCHRE_FROGLIGHT
            currentLoc.block.type = lightMaterial
        }
    }
}