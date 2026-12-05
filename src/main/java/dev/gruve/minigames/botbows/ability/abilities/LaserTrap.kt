package dev.gruve.minigames.botbows.ability.abilities

import dev.gruve.minigames.Main
import dev.gruve.minigames.Util
import dev.gruve.minigames.botbows.ability.AbilityContext.BlockPlace
import dev.gruve.minigames.botbows.ability.AbilityTrigger.OnBlockPlace
import dev.gruve.minigames.botbows.damage.DamageContext
import dev.gruve.minigames.botbows.damage.DamageType
import dev.gruve.minigames.botbows.BotBowsPlayer
import dev.gruve.minigames.botbows.ability.Ability
import dev.gruve.minigames.botbows.ability.AbilityType
import org.bukkit.Bukkit
import org.bukkit.Color
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Particle.DustOptions
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.Skull
import org.bukkit.block.data.type.Slab
import org.bukkit.block.data.type.Stairs
import org.bukkit.block.data.type.Wall
import org.bukkit.scheduler.BukkitRunnable
import org.bukkit.util.Vector
import kotlin.math.abs

class LaserTrap(bp: BotBowsPlayer, hotBarSlot: Int) : Ability(bp, hotBarSlot, AbilityType.LASER_TRAP), OnBlockPlace {
    private var emitter: LaserEmitter? = null

    override fun onPlace(ctx: BlockPlace) {
        Bukkit.getScheduler().runTaskLater(Main.plugin, Runnable {
            val isSameLocation = ctx.blockAgainst == emitter?.block
            if (isSameLocation) {
                updateEmitterOrientation(ctx)
            }
            removeLaser(!isSameLocation)
            val laserBlock = if (isSameLocation) ctx.blockAgainst else ctx.block
            emitter = LaserEmitter(laserBlock, ctx.face).apply {
                runTaskTimer(Main.plugin, 0, 1)
            }
            use()
        }, 1)
    }

    private fun updateEmitterOrientation(ctx: BlockPlace) {
        val skinProfile = (ctx.block.state as Skull).profile
        ctx.blockAgainst.blockData = ctx.block.blockData
        ctx.block.type = Material.AIR

        (ctx.blockAgainst.state as Skull).apply {
            profile = skinProfile
            update()
        }
    }

    override fun unequip() {
        removeLaser()
    }

    override fun reset() {
        removeLaser()
    }

    override fun destroy() {
        removeLaser()
    }

    private fun removeLaser(removeBlock: Boolean = true) {
        emitter?.remove(removeBlock)
        emitter = null
    }

    inner class LaserEmitter(val block: Block, face: BlockFace) : BukkitRunnable() {
        private val origin: Location = block.location.add(0.5, 0.5, 0.5)
        private val center: Location
        private val end: Location
        private val offset: Vector
        private val laserUnitOffset: Vector = face.getDirection()
        private val length: Int
        private val color = bp.team.dyeColor.color
        private val world = block.world
        private val opponents = bp.team.oppositeTeam.players

        init {
            val mid1 = Vector(0.5, 0.5, 0.5).add(face.getDirection().multiply(0.1)) // positions near the center of the block to check for if it collides with. //TODO: find out if there needs to be more checks and not just 2
            val mid2 = mid1.add(face.getDirection().multiply(-0.2))
            var length = 1
            var currentBlock = block
            for (i in 0..99) {
                currentBlock = currentBlock.getRelative(face)

                if (currentBlock.type.isAir || !currentBlock.isSolid || Util.isBlockMiddleTransparent(currentBlock.type)) {
                    length++
                    continue
                }
                val blockData = currentBlock.blockData
                if (currentBlock.type.isOccluding()) break

                if (blockData is Stairs || blockData is Slab || blockData is Wall) { // handling when the ray hits blocks that it should or shouldnt pass thru
                    val shape = currentBlock.blockData.getCollisionShape(currentBlock.location)
                    if (!shape.boundingBoxes.isEmpty()) {
                        val hit = shape.boundingBoxes.any { mid1 in it || mid2 in it }
                        if (hit) break
                    }
                }
                length++
            }
            end = currentBlock.location.add(0.5, 0.5, 0.5).subtract(face.getDirection().multiply(0.6))
            offset = face.getDirection().multiply(-length / 2)
            center = currentBlock.location.add(offset).add(0.5, 0.5, 0.5)
            offset.setX(abs(offset.getX())).setY(abs(offset.getY())).setZ(abs(offset.getZ())) // Its just abs() for every x y z

            this.length = length
        }

        override fun run() {
            for (defender in opponents) {
                val proximity = defender.avatar.location.add(0.0, 1.0, 0.0).subtract(center)
                if (abs(proximity.x) < offset.getX() + 0.5
                    && abs(proximity.y) < offset.getY() + 1
                    && abs(proximity.z) < offset.getZ() + 0.5
                ) {
                    val successful = defender.damage(DamageContext.Player(DamageType.Player.LASER, bp))
                    if (successful) registerSuccess()
                }
            }
            val loc = origin.clone()
            loc.add(laserUnitOffset.clone().multiply(0.5))
            repeat (length) { // laser ray
                world.spawnParticle( // thick laser mist with the same color as the team who placed it
                    Particle.DUST,
                    loc,
                    1,
                    laserUnitOffset.getX(),
                    laserUnitOffset.getY(),
                    laserUnitOffset.getZ(),
                    0.1,
                    DustOptions(color, 1f),
                    true
                )
                world.spawnParticle( // thin red ray where the laser light is
                    Particle.DUST,
                    loc,
                    4,
                    laserUnitOffset.getX(),
                    laserUnitOffset.getY(),
                    laserUnitOffset.getZ(),
                    0.1,
                    DustOptions(Color.RED, 0.2f),
                    true
                )
                loc.add(laserUnitOffset)
            }
            world.spawnParticle( // large red area where the laser ray hits
                Particle.DUST,
                end,
                1,
                0.0,
                0.0,
                0.0,
                1.0,
                DustOptions(Color.RED, 1.5f),
                true
            )
        }

        fun remove(removeBlock: Boolean) {
            cancel()
            if (removeBlock) origin.block.type = Material.AIR
        }
    }
}
