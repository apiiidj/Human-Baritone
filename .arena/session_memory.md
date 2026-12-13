# Current State
_What is being worked on right now, what is unfinished, and the immediate next steps. Always update this section. If the outcome of the most recent action is unknown, say unknown explicitly._

Build 15 DELIVERED, awaiting user in-game test. This round (round 4, commit **4c10609**):
1. **In-place mining fix** (the main user complaint "block right in front is not mined, goes to far one"): new code block in `MineProcess.onTick` inserted between the shaft branch and `updateGoal()` (after line ~158). Gate: `humanMineEnabled && humanMineInPlaceReachable && !shaft.isPresent() && onGround && isSafeToCancel`. Scans `curr` for the nearest non-blacklisted ore with `playerFeet.distSqr <= 16` (4 blocks) that is not Air, passes `filter.has` + `avoidBreaking`, and `RotationUtils.reachable(ctx,pos).isPresent()` → `getLookBehavior().updateTarget(rot,true)` + `switchToBestToolFor` + click if `isLookingAt || isReallyCloseTo(rot)` → REQUEST_PAUSE. Log "[Human] Mining reachable ore in place (cluster rescue)" every 400 ticks (field `humanInPlaceLogTicks`, reset in `mine()`). Constant `HUMAN_IN_PLACE_RADIUS_SQR = 16`.
2. New setting `humanMineInPlaceReachable` = true (Settings.java ~line 941, 26 human* settings now).
3. Speed: `humanMineReactionMean` 2.5→**2.0**, `humanMineGapMean` 1.0→**0.8**.
CI GREEN (run 49122671435). Asset build 15: `baritone-standalone-fabric-1.0.0-human-15-g4c10609.jar` (592383 B, sha256 `62672594a4cbe4042812d35579ccef75273bc962ee1035d8425979003e2fc963`).

NEXT (after user test): if still issues → expect `[Human] Mining reachable ore in place` lines + `[Human] No path…` stall lines in log. Possible follow-ups: extend in-place radius, handle not-onGround case (bot standing under cluster), or address calcFailed blacklist interaction.

# Task
Fork cabaletta/baritone @ 1.21.11 into "Human-Baritone" for MC 1.21.11 Fabric so `#mine` (and related behaviors) act subtly human: varied rotation sweeps, click timing/reaction/misses, movement hesitations — gated by `#set human*` settings, stock behavior when toggled off, original code/license/credits preserved; build via CI + GitHub Release standalone Fabric jar. Phase 2 (done): off-by-one `#mine` crash fixed. Phase 3 (current): in-game behavior tuning. Latest user report (build 13): "Ouai on c'est mieux mais enfaite je mine un endroit avec plein de crying et j'ai fait #mine crying alors oui sa mine mais je sais pas pourquoi il a un block devant lui et il le mine pas puis il va aller prendre un a l'autre bout du monde puis il va s'arrêter puis miner, le faire moi même va aller + vite." → fixed in build 15 (in-place mining + faster mining cadence).

# User Constraints & Corrections
_Explicit standing instructions and corrections the user stated about how the work should be done. Only what the user explicitly directed — never infer._

- User is francophone; keep reports in French, short.
- Human behavior must be gated by `#set human*` settings and restore stock behavior when off (design requirement, user-approved).

# Workspace
_Files and directories that matter._

- /home/user/Human-Baritone — remote github.com/apiiidj/Human-Baritone; branch `arena/22419b9c-human-baritone` at **4c10609** (HEAD, pushed). Phase-3 commits: 952fac8 (tuning r1), 7bc6ae6 (javadoc), d5362de (r2), c609b2d (r3), db36426 (log threshold), **4c10609 (r4: in-place mining + cadence)**. All CI GREEN.
- /tmp/arena-coding-uploads/latestlog-2.txt — user's second game log; FAR AWAY FROM PATH drift @15:08:06 & @15:11:20 (no [Human] stall lines in that log).
- src/main/java/baritone/process/MineProcess.java — in-place mining block after shaft branch (before `updateGoal()`, ~lines 162-199); stall detector (`humanStallTicks`, `updateHumanStallDetector` top of onTick, `[Human] No path…` log, reset in mine()); order-variation block ~199-235; shaft stream 134-138 (x==feet.x && z==feet.z && y>=feet.y && !Air); shaft `if` block 140-153; `blacklistClosestOnFailure` branch ~103-111 on calcFailed; `plausibleToBreak` ~155; `coalesce` ~line 333+ (GoalThreeBlocks/GoalTwoBlocks/GoalBlock); `addNearby` ~490-508.
- src/api/java/baritone/api/Settings.java — 26 human* settings (build 15): humanRotationSpeedMin=12.0/Max=30.0, Overshoot 0.08/1.5, MicroNoise 0.35, FaceJitter 0.35, IdleLook on/6.0, MineReactionMean=**2.0**/StdDev 1.5, MineGapMean=**0.8**/StdDev 0.5, MissChance 0.02/MissTicks 2, OrderVariationChance=0.0 (off)/Margin 6.0, JumpTiming 0.02, SprintDelay 0.03, MicroPause 0.002, ToolSwitchDelay 1, StallLogging true, OffPathTolerance 0.5, **InPlaceReachable=true (new)**. `blacklistClosestOnFailure`=true (stock, line ~1005); `mineGoalUpdateInterval`=5; `legitMine`=false.
- src/main/java/baritone/utils/human/Humanizer.java — MAX_REACTION_TICKS=8 / MAX_GAP_TICKS=6 caps; stateSummary(); singleton.
- src/main/java/baritone/pathing/path/PathExecutor.java — human guard (~380-393); line 147/158 `+ humanOffPathTolerance`; line 149 logs effective threshold.
- src/main/java/baritone/utils/human/HumanAim.java — speed=uniform(min,max); isInteract→speed=max(speed, max(16.0, maxSpeed()*0.5)); casual ×0.7; interact noise ×0.25; NaN reset on toggle-off.
- src/api/java/baritone/api/utils/RotationUtils.java — `reachable(IPlayerContext,BlockPos)` (→Optional<Rotation>, center or side hit, within playerController().getBlockReachDistance()); key API for in-place mining.
- src/api/java/baritone/api/pathing/goals/GoalComposite.java — min heuristic (NOT a bug).
- Other (feature): behavior/LookBehavior.java, utils/BlockBreakHelper.java (reaction/gap/miss), pathing/movement/MovementHelper.java (avoidBreaking, switchToBestToolFor, queueSlotChange), utils/InputOverrideHandler.java, api/utils/Helper.java (logDirect).

# Actions Taken
_Terse ordered log of executed actions._

- (retained) cabaletta/baritone @1.21.11 d0a86df4 → import a76b6db → human package + modified files + settings + CI → log capture via ci-logs branch (later deleted).
- (retained) compile fixes 36701d1 GREEN; jar glob fix f93fd46; crash fix (off-by-one human guard) 6cc1229; CameraPin fix 9140060; r1 952fac8; javadoc 7bc6ae6; r2 d5362de (order-variation off, caps, stall detector) — build 12.
- (retained) Log analysis latestlog-2.txt: no [Human] lines; drift episodes = off-path → repath.
- (retained) r3 build 13: c609b2d (camera speed floor max(16,maxSpeed/2), off-path tolerance +0.5, wobble 2%/3%/0.2%, reaction 2.5/gap 1.0) + db36426 (log effective threshold); asset -14-gdb36426.jar delivered; user: "c'est mieux" + new in-place mining complaint.
- (NEW) Round 4 (build 15, 4c10609): verified `BlockStateInterface.get0` is live (returns AIR outside cached column only for invalid y; fine within view) → added `HUMAN_IN_PLACE_RADIUS_SQR=16`, `humanInPlaceLogTicks` field, in-place mining block in onTick (scan curr for nearest reachable non-Air filter-matching ore within 4 blocks, mirror shaft click logic, log every 400 ticks, REQUEST_PAUSE), new setting `humanMineInPlaceReachable`=true (26 human* settings), reaction 2.5→2.0, gap 1.0→0.8. Braces MineProcess 129/129, Settings 53/53. Pushed → run 49122671435 GREEN; asset `baritone-standalone-fabric-1.0.0-human-15-g4c10609.jar` (592383 B, sha256 62672594a4cbe4042812d35579ccef75273bc962ee1035d8425979003e2fc963). Delivered.

# External Sources
- https://github.com/cabaletta/baritone (1.21.11, head d0a86df4) — source fork; MC 1.21.11, Fabric, JDK 21. Upstream CI ~17 min full; our runs 4-8 min.

# Errors & Dead Ends
- `sed -n "$(grep …)"` fails exit 1 on empty grep. `coalesce` is an INSTANCE method (`private Goal coalesce(` line ~333).
- "Front block not mined, goes far" = MINING-DECISION bug (no horizontal in-place mining; calcFailed→blacklistClosestOnFailure pushes bot to far ore), NOT a camera/drift/timing issue. GoalComposite heuristic is correct.
- In-place mining fix must NOT use the cached `bsi` for far positions (stale cache) — it only reads within ~4 blocks of the player (valid cached range); acceptable, plus explicit AirBlock check.
- GitHub CI: `gh run view --log` fails from sandbox; workflow commits log tail to remote `ci-logs` branch when debugging needed.
- CI asset naming: `baritone-standalone-fabric-1.0.0-human-<N>-g<hash>.jar`, N increments per run; always verify via `gh api releases/tags/v1.0.0-human`.

# Key Results
_Must remain available: exact jar link/sha, config values, architecture notes._

- CURRENT released jar (build 15, just delivered): https://github.com/apiiidj/Human-Baritone/releases/download/v1.0.0-human/baritone-standalone-fabric-1.0.0-human-15-g4c10609.jar (592383 B, sha256 `62672594a4cbe4042812d35579ccef75273bc962ee1035d8425979003e2fc963`), page https://github.com/apiiidj/Human-Baritone/releases/tag/v1.0.0-human.
- Test ask sent to user: dense crying cluster + `#mine crying` → bot should mine the block right in front of it (no "other end of the world"), pace close to manual; log line "[Human] Mining reachable ore in place (cluster rescue)" should appear (rate-limited every 400 ticks). If it still runs far: send new log ([Human] lines).
- 26 human* settings (build 15) as listed in Workspace section.
- CRITICAL ARCHITECTURE (coded): RotationMoveEvent (MixinEntity.moveRelative HEAD, MixinLivingEntity.jumpFromGround PRE) sets WALKING DIRECTION → onPlayerRotationMove/pig() plain peekRotation; humanized camera only in PlayerUpdateEvent PRE (humanPeekRotation), fallFlying→stock; idle-look only while pathing; human angles flow through calculateMouseMove.
- In-place mining code lives in MineProcess.onTick between shaft branch and updateGoal(); click pattern mirrors shaft branch: `getLookBehavior().updateTarget(rot, true)`, `switchToBestToolFor`, `setInputForceState(Input.CLICK_LEFT,true)` if `isLookingAt||isReallyCloseTo(rot)`, REQUEST_PAUSE.
- Stock behaviors (do not change unless user asks): `blacklistClosestOnFailure`=true, `mineGoalUpdateInterval`=5, `legitMine`=false.
