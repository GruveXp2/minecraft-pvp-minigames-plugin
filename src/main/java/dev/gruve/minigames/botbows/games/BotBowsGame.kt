package dev.gruve.minigames.botbows.games

import com.destroystokyo.paper.event.player.PlayerJumpEvent
import dev.gruve.minigames.Main
import dev.gruve.minigames.commands.TestCommand
import dev.gruve.minigames.botbows.stat.MatchResult
import dev.gruve.minigames.botbows.stat.ResultDisplay
import dev.gruve.minigames.botbows.*
import dev.gruve.minigames.botbows.ability.AbilityType
import dev.gruve.minigames.botbows.hazard.Hazard
import dev.gruve.minigames.botbows.hazard.hazards.StormHazard
import dev.gruve.minigames.botbows.team.BotBowsTeam
import dev.gruve.minigames.botbows.team.TeamSide
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.Style
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.title.Title
import org.bukkit.Bukkit
import org.bukkit.WeatherType
import org.bukkit.event.player.PlayerMoveEvent
import org.bukkit.scheduler.BukkitRunnable
import org.bukkit.scheduler.BukkitTask
import java.time.Duration

open class BotBowsGame(val settings: Settings) {
    val lobby: Lobby = settings.lobby
    protected val team1: BotBowsTeam = settings.getTeam(TeamSide.ONE)
    protected val team2: BotBowsTeam = settings.getTeam(TeamSide.TWO)

    protected val players: Set<BotBowsPlayer> = settings.getPlayers()
    val botBowsBoard: BotBowsBoard = BotBowsBoard(lobby) //TODO move this to Settings instead so game wont crash
    protected val hazards: Collection<Hazard> = settings.hazardSettings.createActiveHazards()

    var canMove: Boolean = true
    var canInteract: Boolean = false // if youre able to shoot or use abilities
    var activeRound: Boolean = false // if the game is currently ongoing, this includes the countdown in the start of rounds
    protected var round: Int = 0
    private var roundTimer: BukkitTask? = null
    private var startRoundTask: BukkitTask? = null
    private var roundCountdown: BukkitTask? = null
    private var botBowsGiver: BukkitTask? = null

    var matchResult: MatchResult = MatchResult(settings.mapSettings.currentMap, players)

    open fun leaveGame(bp: BotBowsPlayer) {
        val team = bp.team
        settings.leaveGame(bp)
        botBowsBoard.removePlayerScore(bp)
        if (team.isEmpty) Bukkit.getScheduler().runTaskLater(Main.plugin, Runnable { endGame() }, 10L)
    }

    open fun startGame() {
        if (TestCommand.debugging) {
            lobby.messagePlayers(Component.text("WARNING: test mode is on, match data wont be saved!", NamedTextColor.YELLOW))
            lobby.messagePlayers(
                Component.text("To turn off test mode, run ")
                    .append(Component.text("/test toggle_debugging", NamedTextColor.AQUA)
                        .clickEvent(ClickEvent.clickEvent(
                            ClickEvent.Action.RUN_COMMAND,
                            ClickEvent.Payload.string("/test toggle_debugging")
                        ))
                    )
            )
        }
        val teamManager = botBowsBoard.createBoard()
        startRound()
        hazards.forEach { it.init(players) }

        // legger til player liv osv
        players.forEach {
            it.initBattle(teamManager)
            botBowsBoard.updatePlayerScore(it)
        }
        botBowsBoard.initPlayers() // makes the player join the Team's to get the correct color outline
        botBowsBoard.updateTeamScores()
        players.forEach { it.start() }
        botBowsGiver = object : BukkitRunnable() {
            override fun run() {
                lobby.getPlayers().filter { !it.isInvulnerable && !it.hasIncreasedShootingSpeed }.forEach { it.reloadBotBow() }
            }
        }.runTaskTimer(Main.plugin, 100L, 10L)
    }

    open fun startRound() {
        round++
        val abilitySettings = settings.abilitySettings
        if (abilitySettings.isRandomizerMode) {
            players.forEach { bp ->
                bp.unequipAbilities(true)
                AbilityType.entries
                    .filter { it !in abilitySettings.getBanned() }
                    .filter { !abilitySettings.isUniqueMode || !abilitySettings.isEquippedByTeam(bp, it)}
                    .shuffled().take(bp.settings.maxAbilities)
                    .forEach { bp.equipAbility(it) }
            }
        }
        players.forEach {
            it.revive()
            it.readyAbilities()
        }
        team1.tpPlayersToSpawn()
        team2.tpPlayersToSpawn()
        canMove = false
        canInteract = false
        activeRound = true
        roundCountdown = RoundCountdown().runTaskTimer(
            Main.plugin,
            0L,
            if (TestCommand.debugging) 5L else 20L
        ) // mens de er på spawn, kan de ikke bevege seg og det er nedtelling til det begynner
        val roundDuration = settings.winConditionSettings.roundDuration
        if (roundDuration != 0) {
            roundTimer = RoundTimer(roundDuration).runTaskTimer(Main.plugin, 200L, 20L)
        }
    }

    fun triggerHazards() {
        hazards.forEach { it.triggerOnChance(players) }
    }

    val stormHazard: Hazard?
        get() = hazards.filterIsInstance<StormHazard>().firstOrNull()

    open fun handleMovement(e: PlayerMoveEvent, bp: BotBowsPlayer) {
        if (canMove) {
            BotBows.handleMovement(e)
            if (e.from.distanceSquared(e.to) > 0.002) bp.onMovement()
        } else {
            freezePlayer(bp)
        }
    }

    fun handleJump(e: PlayerJumpEvent) {
        if (!canMove) return
        BotBows.handleJump(e)
    }

    private fun freezePlayer(bp: BotBowsPlayer) {
        val spawnPos = bp.team.getSpawnPos(bp)
        if (bp.location.x == spawnPos.x && bp.location.z == spawnPos.z) {
            return
        }
        bp.teleport(spawnPos)
    }

    fun check4Elimination(dedPlayer: BotBowsPlayer) {
        val losingTeam = dedPlayer.team

        if (losingTeam.isEliminated) {
            Bukkit.getScheduler().runTaskLater(Main.plugin, Runnable { endRound() }, 2L)
        }
    }

    fun endRound(alsoEndGame: Boolean = false) {
        if (!activeRound) return
        activeRound = false
        onRoundEnd()

        var winningSide: TeamSide? = null
        if ((team1.isEliminated || team2.isEliminated) && team1.isEliminated != team2.isEliminated) {
            winningSide = if (team1.isEliminated && !team2.isEliminated) TeamSide.TWO else TeamSide.ONE
        } else { // check who has most hp left
            val team1Percentage = team1.healthPercentage
            val team2Percentage = team2.healthPercentage
            val team1ResultColor: NamedTextColor
            val team2ResultColor: NamedTextColor

            if (team1Percentage > team2Percentage) {
                winningSide = TeamSide.ONE
                team1ResultColor = NamedTextColor.GREEN
                team2ResultColor = NamedTextColor.RED
            } else if (team1Percentage < team2Percentage) {
                winningSide = TeamSide.TWO
                team1ResultColor = NamedTextColor.RED
                team2ResultColor = NamedTextColor.GREEN
            } else {
                team1ResultColor = NamedTextColor.YELLOW
                team2ResultColor = NamedTextColor.YELLOW
            }
            lobby.messagePlayers(
                Component.empty()
                    .append(Component.text("Round over!\n", NamedTextColor.RED, TextDecoration.BOLD))
                    .append(team1.toComponent())
                    .append(Component.text(": $team1Percentage% hp left\n", team1ResultColor))
                    .append(team2.toComponent())
                    .append(Component.text(": $team2Percentage% hp left\n", team2ResultColor))
            )
        }

        if (winningSide != null) {
            val winningTeam = settings.getTeam(winningSide)
            lobby.messagePlayers(
                winningTeam.toComponent()
                .append(Component.text(" won the round!", NamedTextColor.GREEN))
            )

            val losingTeam = winningTeam.oppositeTeam
            val isDynamicScoring = settings.winConditionSettings.isDynamicScoring
            val winScore = if (isDynamicScoring) calculateDynamicScore(winningTeam, losingTeam) else 1

            winningTeam.addPoints(winScore)
            lobby.titlePlayers(Component.text("${winningTeam.displayName} +$winScore", winningTeam.color), 2)
            botBowsBoard.updateTeamScores()
        } else {
            lobby.messagePlayers(Component.text("The round ended in a tie!", NamedTextColor.YELLOW))
            lobby.titlePlayers(Component.text("DRAW", NamedTextColor.YELLOW), 2)
        }

        lobby.messagePlayers( // team1: %d points, team2: %d points
            team1.toComponent()
                .append(Component.text(": ", NamedTextColor.WHITE))
                .append(Component.text("${team1.points}\n", NamedTextColor.GREEN))
                .append(team2.toComponent())
                .append(Component.text(": ", NamedTextColor.WHITE))
                .append(Component.text(team2.points, NamedTextColor.GREEN))
        )
        roundTimer?.cancel()
        if (settings.rain > 0) {
            Main.WORLD.setStorm(false)
            Bukkit.getOnlinePlayers().forEach { it.resetPlayerWeather() }
        }
        players.forEach {
            it.resetAbilities()
            it.clearEffects()
        }
        hazards.forEach { if (it.isActive) it.end() }

        var gameWinner: BotBowsTeam? = null


        if (winningSide != null) {
            val winningTeam = settings.getTeam(winningSide)
            val winScoreThreshold = settings.winConditionSettings.winScoreThreshold
            if (winningTeam.points >= winScoreThreshold && winScoreThreshold > 0) {
                gameWinner = winningTeam
            }
        }
        if (alsoEndGame) {
            gameWinner = if (team1.points > team2.points) team1 else if (team1.points < team2.points) team2 else null
        }
        if (gameWinner != null || alsoEndGame) {
            postGame(gameWinner)
        } else {
            canInteract = false
            startRoundTask = Bukkit.getScheduler().runTaskLater(Main.plugin, Runnable { startRound() }, 40L)
        }
    }

    open fun onRoundEnd() {}

    private fun calculateDynamicScore(winningTeam: BotBowsTeam, losingTeam: BotBowsTeam): Int {
        val hpLeft = winningTeam.players.sumOf { it.hp }
        lobby.messagePlayers(Component.text("${hpLeft}p for remaining hp", winningTeam.color))

        val enemyHpTaken = losingTeam.players.sumOf { it.settings.maxHealth }
        lobby.messagePlayers(Component.text("${enemyHpTaken}p for enemy hp lost", winningTeam.color))

        return hpLeft + enemyHpTaken
    }

    open fun postGame(winningTeam: BotBowsTeam?) {
        canMove = true
        matchResult.rounds = round
        if (winningTeam == null) {
            lobby.messagePlayers(
                Component.text(
                    "================\n" +
                            "The game ended in a tie after $round round${if (round == 1) "" else "s"}\n" +
                            "================", settings.mapSettings.currentMap.tieColor
                )
            )
            if (Main.plugin.isEnabled) showPostGameStats(team1)
        } else {
            matchResult.team1Won = winningTeam == team1
            lobby.messagePlayers(
                Component.text(
                    "================\n" +
                            "TEAM ${winningTeam.displayName.uppercase()} won the game after $round round${if (round == 1) "" else "s"}! GG\n" +
                            "================", winningTeam.color
                )
            )
            showPostGameTitle(winningTeam)
            if (Main.plugin.isEnabled) showPostGameStats(winningTeam)
        }

        if (!TestCommand.debugging) Main.plugin.statsService.saveMatchResult(matchResult)

        Main.WORLD.apply {
            isThundering = false
            setStorm(false)
            clearWeatherDuration = 10000
        }
        team1.reset()
        team2.reset()
        if (Main.plugin.isEnabled) lobby.reset() else lobby.destroy()
        botBowsGiver?.cancel()
    }

    private fun showPostGameTitle(winningTeam: BotBowsTeam) {
        val losingTeam = winningTeam.oppositeTeam
        winningTeam.players.forEach {
            it.avatar.showTitle(Title.title(
                Component.text("Victory", winningTeam.color), Component.text(""),
                Title.Times.times(Duration.ofMillis(500), Duration.ofSeconds(3), Duration.ofSeconds(1))
            ))
        }
        losingTeam.players.forEach {
            it.avatar.showTitle(Title.title(
                Component.text("Defeat", losingTeam.color), Component.text(""),
                Title.Times.times(Duration.ofMillis(500), Duration.ofSeconds(3), Duration.ofSeconds(1))
            ))
        }
    }

    private fun showPostGameStats(winningTeam: BotBowsTeam?) {
        val statsLocation = winningTeam?.tribunePos?.clone() ?: BotBows.GLOBAL_LOBBY_LOCATION.clone()
        players.forEach {
            it.teleport(statsLocation)
            it.revive()
        }
        val statsLocY = statsLocation.blockY
        statsLocation.add(statsLocation.getDirection().multiply(10))
        statsLocation.y = statsLocY + 3.0
        statsLocation.pitch = 0f

        lobby.resultDisplay = ResultDisplay(statsLocation, matchResult)
        Bukkit.getScheduler().runTaskLater(Main.plugin, Runnable { lobby.cleanupResultDisplay() }, 300 * 20L)
    }

    fun endGame(ender: BotBowsPlayer) {
        lobby.messagePlayers(Component.text("The game was ended by ").append(ender.name))
        endRound(true)
    }

    fun endGame() { // the game has ended, check who won
        roundTimer?.cancel()
        startRoundTask?.cancel()
        roundCountdown?.cancel()
        hazards.forEach { if (it.isActive) it.end() }

        if (team1.points == team2.points) {
            postGame(null)
        } else if (team1.points > team2.points) {
            postGame(team1)
        } else {
            postGame(team2)
        }
    }

    inner class RoundCountdown : BukkitRunnable() {
        var timeUntilStart: Int = 5

        override fun run() {
            if (timeUntilStart > 0) {
                lobby.messagePlayers(
                    Component.text("Round $round", Style.style(NamedTextColor.GREEN, TextDecoration.BOLD))
                        .append(Component.text(" is starting in "))
                        .append(Component.text("$timeUntilStart", NamedTextColor.GOLD))
                )
            } else {
                lobby.messagePlayers(
                    Component.text("Round $round", Style.style(NamedTextColor.GREEN, TextDecoration.BOLD))
                        .append(Component.text(" has started!"))
                )
                canMove = true
                canInteract = true

                triggerHazards()

                if (settings.rain > 0 && !(stormHazard?.isActive ?: false)) {
                    Main.WORLD.setStorm(true)
                    Bukkit.getOnlinePlayers().forEach { it.setPlayerWeather(WeatherType.CLEAR) }
                }
                cancel()
            }
            timeUntilStart--
        }
    }

    inner class RoundTimer(minutes: Int) : BukkitRunnable() {
        var time: Int = minutes * 60

        override fun run() {
            when (time) {
                300, 180, 120, 60 -> lobby.messagePlayers(
                    Component.text("Round ends in ")
                        .append(Component.text(time / 60, NamedTextColor.YELLOW))
                        .append(Component.text(" minute${if (time == 60) "" else "s"}"))
                )

                30, 10 -> lobby.messagePlayers(
                    Component.text("Round ends in ", NamedTextColor.YELLOW)
                        .append(Component.text(time, NamedTextColor.GOLD))
                        .append(Component.text(" seconds", NamedTextColor.YELLOW))
                )

                0 -> {
                    endRound()
                    cancel()
                }

                else -> {
                    if (time % 300 == 0) {
                        lobby.messagePlayers(
                            Component.text("Round ends in ")
                                .append(Component.text(time / 60))
                                .append(Component.text(" minutes"))
                        )
                    }
                }
            }
            time--
        }
    }
}