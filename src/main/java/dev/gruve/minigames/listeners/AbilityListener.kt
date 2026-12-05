package dev.gruve.minigames.listeners

import dev.gruve.minigames.Main
import dev.gruve.minigames.botbows.ability.AbilityContext.*
import dev.gruve.minigames.botbows.ability.AbilityTrigger.OnMelee
import dev.gruve.minigames.botbows.ability.AbilityTrigger.OnProjectileHit
import dev.gruve.minigames.commands.TestCommand
import dev.gruve.minigames.botbows.BotBows
import dev.gruve.minigames.botbows.BotBowsPlayer
import dev.gruve.minigames.botbows.ability.AbilityType
import dev.gruve.minigames.botbows.ability.PotionAbility
import dev.gruve.minigames.botbows.ability.abilities.*
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.WeatherType
import org.bukkit.block.BlockFace
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.Arrow
import org.bukkit.entity.Player
import org.bukkit.entity.ThrownPotion
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.entity.*
import org.bukkit.event.player.*
import org.bukkit.inventory.ItemStack

class AbilityListener : Listener {
    @EventHandler
    fun onProjectileLaunch(e: ProjectileLaunchEvent) {
        val p = e.entity.shooter as? Player ?: return
        val bp: BotBowsPlayer = BotBows.getBotBowsPlayer(p) ?: return

        if (e.entity is Arrow) {
            val arrow = e.entity
            val itemInMainHand = p.inventory.itemInMainHand
            if (AbilityType.fromItem(itemInMainHand) == AbilityType.SPLASH_BOW) {
                (bp.getAbility(AbilityType.SPLASH_BOW) as SplashBow).onLaunch(Launch(arrow))
            } else if (itemInMainHand.type == Material.CROSSBOW) {
                arrow.setGravity(false)
                if (bp.hasAbilityEquipped(AbilityType.THUNDER_BOW)
                    && (bp.getAbility(AbilityType.THUNDER_BOW) as ThunderBow).isActive
                ) {
                    (bp.getAbility(AbilityType.THUNDER_BOW) as ThunderBow).onLaunch(Launch(arrow))
                }
            }
        } else if (e.entity is ThrownPotion) {
            val potion = e.entity as ThrownPotion
            if (potion.item.type == Material.LINGERING_POTION) {
                LingeringPotionTrap.giveRandomEffect(potion)
            }
        }
    }

    @EventHandler
    fun onPotionAbilityUse(e: PlayerItemConsumeEvent) {
        val p = e.player
        val bp = BotBows.getBotBowsPlayer(p) ?: return
        val type = AbilityType.fromItem(e.item) ?: return
        if (!bp.lobby.isGameActive) {
            e.isCancelled = true // kanke bruke abilities i lobbyen
            return
        }
        when (type) {
            AbilityType.BABY_POTION, AbilityType.CHARGE_POTION, AbilityType.KARMA_POTION, AbilityType.HEALING -> bp.getAbility(type).use()
            else -> error("not a registered potion")
        }
    }

    @EventHandler
    fun onLingeringPotionSplash(e: LingeringPotionSplashEvent) {
        val potion = e.entity
        val thrower = potion.shooter as? Player ?: return
        val throwerBp = BotBows.getBotBowsPlayer(thrower) ?: return

        val ability = throwerBp.getAbility(AbilityType.LINGERING_POTION) as LingeringPotionTrap
        ability.onSplash(e)
    }

    @EventHandler
    fun onCloudApply(e: AreaEffectCloudApplyEvent) {
        val cloud = e.entity
        val cloudOwningBp = LingeringPotionTrap.getCloudOwner(cloud) ?: return

        val ability = cloudOwningBp.getAbility(AbilityType.LINGERING_POTION) as LingeringPotionTrap
        ability.onCloudApply(e)
    }

    @EventHandler
    fun onAbilityDrop(e: PlayerDropItemEvent) {
        val p = e.player
        val bp = BotBows.getBotBowsPlayer(p) ?: return
        val type = AbilityType.fromItem(e.itemDrop.itemStack) ?: return
        if (!bp.hasAbilityEquipped(type)) return  // kan droppe itemet hvis det ikke var equippa

        e.isCancelled = true // kanke droppe ability items
    }

    @EventHandler
    fun onArrowHit(e: ProjectileHitEvent) {
        val projectile = e.entity
        if (projectile !is Arrow) return
        if (projectile.shooter !is Player) return // den som skøyt


        if (projectile.hasMetadata("botbows_ability")) {
            val ability = projectile.getMetadata("botbows_ability").first().value() as? OnProjectileHit ?: return
            ability.onHit(e)
        }
    }

    @EventHandler
    fun onSwing(e: PlayerAnimationEvent) { // left clicking but not hitting anything
        val p = e.player
        val bp = BotBows.getBotBowsPlayer(p) ?: return
        val type = AbilityType.fromItem(p.inventory.itemInMainHand) ?: return
        if (bp.lobby.isGameActive && type == AbilityType.COOL_ROD) {
            bp.getAbility(AbilityType.COOL_ROD).use()
        }
    }

    @EventHandler
    fun onRiptide(e: PlayerRiptideEvent) {
        val attacker = e.player
        val attackerBp = BotBows.getBotBowsPlayer(attacker) ?: return
        if (!attackerBp.hasAbilityEquipped(AbilityType.BUBBLE_JET)) return

        Bukkit.getScheduler().runTaskLater(Main.plugin, Runnable {
            if (!(attackerBp.lobby.botBowsGame!!.stormHazard?.isActive ?: false)) {
                attacker.setPlayerWeather(WeatherType.CLEAR)
            } else {
                attacker.resetPlayerWeather()
            }
        }, 10L)
        attackerBp.getAbility(AbilityType.BUBBLE_JET).use()
    }

    @EventHandler
    fun onBlockPlace(e: BlockPlaceEvent) {
        val bp = BotBows.getBotBowsPlayer(e.player) ?: return
        val type = AbilityType.fromItem(e.itemInHand) ?: return

        if (type == AbilityType.LASER_TRAP) {
            val face = e.blockAgainst.getFace(e.blockPlaced)!!

            if (!e.blockReplacedState.type.isAir) {
                e.isCancelled = true
                return
            }
            (bp.getAbility(type) as LaserTrap).onPlace(BlockPlace(e.blockPlaced, e.blockAgainst, face))
        }
    }

    companion object {
        fun onAbilityUse(e: PlayerInteractEvent) {
            val p = e.player
            val bp = BotBows.getBotBowsPlayer(p) ?: return
            val abilityItem = e.item ?: return
            val type = AbilityType.fromItem(abilityItem) ?: return

            if (!bp.lobby.isGameActive && !TestCommand.testAbilities || !bp.lobby.botBowsGame!!.canInteract) {
                e.isCancelled = true // kanke bruke abilities i lobbyen
                return
            }
            when (type) {
                AbilityType.ENDER_PEARL, AbilityType.RADAR, AbilityType.THUNDER_BOW,
                AbilityType.SALMON_SLAP, AbilityType.LINGERING_POTION -> bp.getAbility(type).use()

                AbilityType.BUBBLE_JET -> {
                    p.resetPlayerWeather()
                    p.inventory.itemInMainHand.addEnchantment(Enchantment.RIPTIDE, 3)
                    Bukkit.getScheduler().runTaskLater(Main.plugin, Runnable {
                        if (!(bp.lobby.botBowsGame!!.stormHazard?.isActive ?: false)) {
                            p.setPlayerWeather(WeatherType.CLEAR)
                        } else {
                            p.resetPlayerWeather()
                        }
                    }, 60L)
                }

                AbilityType.CREEPER_TRAP -> {
                    val clickedBlock = e.clickedBlock ?: return
                    val face = e.blockFace
                    var spawnBlock = clickedBlock.getRelative(face)
                    if (spawnBlock.getRelative(BlockFace.UP).type.isSolid()) return

                    while (!spawnBlock.getRelative(BlockFace.DOWN).type.isSolid()) {
                        spawnBlock = spawnBlock.getRelative(BlockFace.DOWN)
                    }
                    val placeLoc = spawnBlock.location.add(0.5, 0.0, 0.5)

                    (bp.getAbility(type) as CreeperTrap).trigger(EntityPlace(placeLoc))
                }

                AbilityType.BABY_POTION, AbilityType.CHARGE_POTION, AbilityType.KARMA_POTION -> PotionAbility.createPotionRadiusEffect(bp)
                AbilityType.HEALING -> {
                    if (bp.isFullyHealed) {
                        e.isCancelled = true
                        bp.avatar.message(Component.text("You are already fully healed", NamedTextColor.YELLOW))
                    }
                }
                AbilityType.SPLASH_BOW, AbilityType.COOL_ROD, AbilityType.LASER_TRAP -> {}
            }
        }

        fun onSlap(
            e: EntityDamageByEntityEvent,
            attackerBp: BotBowsPlayer,
            defenderBp: BotBowsPlayer,
            weapon: ItemStack
        ) {
            if (attackerBp.team == defenderBp.team) {
                e.isCancelled = true
                return
            }
            val type = AbilityType.fromItem(weapon) ?: return
            val ability = attackerBp.getAbility(type)
            if (ability is OnMelee) {
                ability.trigger(Melee(defenderBp))
            }
            e.isCancelled = true
        }
    }
}
