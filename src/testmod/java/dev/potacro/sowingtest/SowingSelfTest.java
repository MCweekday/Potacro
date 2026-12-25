package dev.potacro.sowingtest;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.DoubleSummaryStatistics;
import java.util.List;
import java.util.Random;

import dev.potacro.sowing.SowingClient;
import dev.potacro.sowing.SowingConfig;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Element;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SowingSelfTest implements ClientModInitializer {
    private static final Logger LOG = LoggerFactory.getLogger("SOWTEST");
    private static final int FARM_Y = -61;
    private static final double EYE = 1.62;

    private int t = -1;
    private boolean done;
    private double mark;
    private int sweepEnd = -1;
    private int screenTicks;
    private int filledAt;
    private int trial;
    private int round;
    private int frames;
    private DoubleSummaryStatistics viewTurn = new DoubleSummaryStatistics();
    private DoubleSummaryStatistics lookTurn = new DoubleSummaryStatistics();
    private float lastView;
    private float lastLook;
    private int sells;
    private boolean simulateSale;
    private long clock;
    private DoubleSummaryStatistics tickCost = new DoubleSummaryStatistics();
    private DoubleSummaryStatistics drawCost = new DoubleSummaryStatistics();
    private final Random random = new Random(1);

    @Override
    public void onInitializeClient() {
        ClientSendMessageEvents.COMMAND.register(command -> {
            if (command.equals("sellall POTATO")) {
                sells++;
                ClientPlayerEntity p = MinecraftClient.getInstance().player;
                LOG.info("[SOWTEST] Sell command: offhand {}, screen {}", p.getOffHandStack(), MinecraftClient.getInstance().currentScreen);
                for (int i = 0; simulateSale && i < 36; i++) {
                    if (p.getInventory().main.get(i).isOf(Items.POTATO)) {
                        cmd(p, "item replace entity @s container." + i + " with air");
                    }
                }
            }
        });

        Identifier before = new Identifier("sowingtest", "before");
        Identifier after = new Identifier("sowingtest", "after");
        Identifier test = new Identifier("sowingtest", "test");
        ClientTickEvents.END_CLIENT_TICK.addPhaseOrdering(before, Event.DEFAULT_PHASE);
        ClientTickEvents.END_CLIENT_TICK.addPhaseOrdering(Event.DEFAULT_PHASE, after);
        ClientTickEvents.END_CLIENT_TICK.addPhaseOrdering(after, test);
        ClientTickEvents.END_CLIENT_TICK.register(before, mc -> clock = System.nanoTime());
        ClientTickEvents.END_CLIENT_TICK.register(after, mc -> tickCost.accept((System.nanoTime() - clock) / 1000.0));
        ClientTickEvents.END_CLIENT_TICK.register(test, this::tick);
        WorldRenderEvents.BEFORE_DEBUG_RENDER.addPhaseOrdering(before, Event.DEFAULT_PHASE);
        WorldRenderEvents.BEFORE_DEBUG_RENDER.addPhaseOrdering(Event.DEFAULT_PHASE, after);
        WorldRenderEvents.BEFORE_DEBUG_RENDER.register(before, context -> clock = System.nanoTime());
        WorldRenderEvents.BEFORE_DEBUG_RENDER.register(after, context -> {
            drawCost.accept((System.nanoTime() - clock) / 1000.0);

            float view = context.camera().getYaw();
            float look = MinecraftClient.getInstance().player.getYaw();
            viewTurn.accept(Math.abs(MathHelper.wrapDegrees(view - lastView)));
            lookTurn.accept(Math.abs(MathHelper.wrapDegrees(look - lastLook)));
            lastView = view;
            lastLook = look;
        });
    }

    private void tick(MinecraftClient mc) {
        if (done) {
            mc.scheduleStop();
            return;
        }
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null) {
            return;
        }
        t++;
        try {
            if ("gui".equals(System.getenv("SOWTEST"))) {
                stepGui(mc, p);
            } else if ("sell".equals(System.getenv("SOWTEST"))) {
                stepSell(mc, p);
            } else if ("crops".equals(System.getenv("SOWTEST"))) {
                stepCrops(mc, p);
            } else if ("patch".equals(System.getenv("SOWTEST")) || "jump".equals(System.getenv("SOWTEST"))) {
                stepPatch(mc, p);
            } else {
                step(mc, p);
            }
        } catch (Exception e) {
            LOG.error("[SOWTEST] Failed", e);
            mc.scheduleStop();
        }
    }

    private void step(MinecraftClient mc, ClientPlayerEntity p) throws Exception {
        if (t == 20) {
            cmd(p, "gamerule randomTickSpeed 0");
            cmd(p, "gamerule doDaylightCycle false");
            cmd(p, "time set noon");
            cmd(p, "gamemode survival");
            cmd(p, "tp @s 0.5 -60 0.5 0 45");
            cmd(p, "fill -3 -60 -2 3 -60 2 air");
            cmd(p, "fill -3 -61 -2 3 -61 2 grass_block");
            cmd(p, "fill -3 -61 1 3 -61 2 farmland");
            cmd(p, "fill -3 -61 -2 3 -61 -1 farmland");
            cmd(p, "clear @s");
            cmd(p, "item replace entity @s hotbar.0 with potato 64");
            p.getInventory().selectedSlot = 0;
        }
        if (t == 58 || t == 125 || t == 140) {
            mc.inGameHud.getChatHud().clear(true);
        }
        if (t == 70) {
            LOG.info("[SOWTEST] Highlight: {} empty plots (expected 28), hand {}", highlighted().size(), p.getMainHandStack());
            ScreenshotRecorder.saveScreenshot(mc.runDirectory, mc.getFramebuffer(), text -> { });
        }

        if (t >= 80 && t < 108) {
            int i = (t - 80) / 2;
            int x = i < 7 ? -3 + i : 3 - (i - 7);
            lookAt(p, x, i < 7 ? 1 : 2);
            held(true);
        }
        if (t >= 80 && t <= 110 && t % 2 == 0) {
            LOG.info("[SOWTEST] A tick {}: planted {}", t - 80, planted(mc, 1) + planted(mc, 2));
        }
        if (t == 110) {
            held(false);
        }
        if (t == 125) {
            LOG.info("[SOWTEST] A result: planted {} of 14, {} still listed (expected 14)", planted(mc, 1) + planted(mc, 2), highlighted().size());
            p.setYaw(180);
            p.setPitch(45);
        }
        if (t == 129) {
            ScreenshotRecorder.saveScreenshot(mc.runDirectory, mc.getFramebuffer(), text -> { });
        }

        if (t == 132) {
            lookAt(p, -3, -1);
            cmd(p, "clear @s");
            cmd(p, "item replace entity @s hotbar.0 with potato 2");
            cmd(p, "item replace entity @s inventory.5 with potato 64");
        }
        if (t >= 150 && t < 220) {
            lookAt(p, -3 + (t - 150) / 10, -1);
            held(true);
        }
        if (t == 220) {
            held(false);
        }
        if (t == 235) {
            ItemStack hand = p.getMainHandStack();
            LOG.info("[SOWTEST] B result: planted {} of 7, next row {}, hand {} (expected: 59 potatoes minus the next row count), inventory slot {}",
                    planted(mc, -1), planted(mc, -2), hand, p.getInventory().main.get(14));
        }

        if (t == 240) {
            Method scan = SowingClient.class.getDeclaredMethod("scan", World.class, BlockPos.class);
            scan.setAccessible(true);
            SowingClient probe = new SowingClient();
            long start = 0;
            for (int i = 0; i < 4000; i++) {
                if (i == 2000) {
                    start = System.nanoTime();
                }
                scan.invoke(probe, mc.world, p.getBlockPos());
            }
            LOG.info("[SOWTEST] C single scan: {}us", fmt((System.nanoTime() - start) / 2000 / 1000.0));
        }

        if (t == 345) {
            cmd(p, "clear @s");
            cmd(p, "tp @s -20.5 -60 0.5 0 0");
        }
        if (t == 360) {
            mc.options.forwardKey.setPressed(true);
            mc.options.sprintKey.setPressed(true);
        }
        if (t == 370 || t == 410) {
            mark = p.getZ();
        }
        if (t == 350 || t == 365 || t == 385 || t == 425) {
            LOG.info("[SOWTEST] D state t={}: x={} z={} yaw={} screen={} sprinting={} using={} sneaking={} forwardKey={} input={}/{} food={} hand={}",
                    t, fmt(p.getX()), fmt(p.getZ()), fmt(p.getYaw()), mc.currentScreen, p.isSprinting(), p.isUsingItem(),
                    p.isSneaking(), mc.options.forwardKey.isPressed(), fmt(p.input.movementForward), fmt(p.input.movementSideways),
                    p.getHungerManager().getFoodLevel(), p.getMainHandStack());
        }
        if (t == 400) {
            LOG.info("[SOWTEST] D sprint: {} blocks in 30 ticks ({} blocks/s)", fmt(p.getZ() - mark), fmt((p.getZ() - mark) / 1.5));
            mc.options.jumpKey.setPressed(true);
        }
        if (t == 440) {
            LOG.info("[SOWTEST] D sprint jump: {} blocks in 30 ticks ({} blocks/s)", fmt(p.getZ() - mark), fmt((p.getZ() - mark) / 1.5));
            mc.options.jumpKey.setPressed(false);
            mc.options.forwardKey.setPressed(false);
            mc.options.sprintKey.setPressed(false);
        }

        if (t == 450) {
            cmd(p, "fill 0 -60 6 3 -60 45 air");
            cmd(p, "fill 0 -61 6 3 -61 45 farmland");
            cmd(p, "item replace entity @s hotbar.0 with potato 64");
            cmd(p, "item replace entity @s inventory.0 with potato 64");
            cmd(p, "item replace entity @s hotbar.4 with potato 64");
            cmd(p, "tp @s 1.5 -60 6.5 0 30");
            p.getInventory().selectedSlot = 0;
        }
        if (t == 475) {
            mc.inGameHud.getChatHud().clear(true);
        }
        if (t >= 478 && (sweepEnd < 0 || t < sweepEnd + 30)) {
            ScreenshotRecorder.saveScreenshot(mc.runDirectory, String.format("frame_%04d.png", t - 478),
                    mc.getFramebuffer(), text -> { });
        }
        if (t == 490) {
            mark = p.getZ();
            held(true);
            mc.options.forwardKey.setPressed(true);
            mc.options.sprintKey.setPressed(true);
        }
        if (t > 490 && sweepEnd < 0) {
            mc.options.forwardKey.setPressed(true);
            mc.options.sprintKey.setPressed(true);
        }
        if (t > 490 && sweepEnd < 0 && (t - 490) % 20 == 0) {
            LOG.info("[SOWTEST] E tick {}: z={} planted {} sprinting={}", t - 490, fmt(p.getZ()), strip(mc), p.isSprinting());
        }
        if (t > 490 && sweepEnd < 0 && (p.getZ() >= 46.5 || t >= 990)) {
            sweepEnd = t;
            held(false);
            mc.options.forwardKey.setPressed(false);
            mc.options.sprintKey.setPressed(false);
            double seconds = (t - 490) / 20.0;
            LOG.info("[SOWTEST] E travel: {} blocks in {}s ({} blocks/s)", fmt(p.getZ() - mark), fmt(seconds), fmt((p.getZ() - mark) / seconds));
        }
        if (sweepEnd > 0 && t == sweepEnd + 15) {
            StringBuilder missing = new StringBuilder();
            for (int z = 6; z <= 45; z++) {
                for (int x = 0; x <= 3; x++) {
                    if (!mc.world.getBlockState(new BlockPos(x, FARM_Y + 1, z)).isOf(Blocks.POTATOES)) {
                        missing.append('(').append(x).append(',').append(z).append(") ");
                    }
                }
            }
            LOG.info("[SOWTEST] E result: planted {} of 160, missed: {}", strip(mc), missing.length() == 0 ? "none" : missing);
        }

        if (sweepEnd > 0 && t == sweepEnd + 20) {
            cmd(p, "fill -3 -60 -2 3 -60 -1 air");
            cmd(p, "clear @s");
            cmd(p, "tp @s 0.5 -60 0.5 180 45");
            p.getInventory().selectedSlot = 0;
        }
        if (sweepEnd > 0 && t == sweepEnd + 38) {
            cmd(p, "item replace entity @s weapon.offhand with potato 2");
            cmd(p, "item replace entity @s hotbar.6 with potato 64");
        }
        if (sweepEnd > 0 && t >= sweepEnd + 50 && t < sweepEnd + 120) {
            lookAt(p, -3 + (t - sweepEnd - 50) / 10, -1);
            held(true);
        }
        if (sweepEnd > 0 && t == sweepEnd + 120) {
            held(false);
        }
        if (sweepEnd > 0 && t == sweepEnd + 140) {
            LOG.info("[SOWTEST] F result (offhand): planted {} of 7, main hand {}, offhand {} (expected: about 59 potatoes in offhand), hotbar slot 7 {}",
                    planted(mc, -1), p.getMainHandStack(), p.getOffHandStack(), p.getInventory().main.get(6));
        }

        int g = sweepEnd > 0 ? t - sweepEnd : -1;
        if (g == 145) {
            SowingConfig.enabled = false;
        }
        if (g == 155) {
            LOG.info("[SOWTEST] G mod disabled: {} empty plots listed (expected 0)", highlighted().size());
            SowingConfig.enabled = true;
            SowingConfig.sweep = false;
            cmd(p, "tp @s 1.5 -60 6.5 0 30");
        }
        if ((g >= 170 && g < 190) || (g >= 210 && g < 230)) {
            held(true);
            mc.options.forwardKey.setPressed(true);
            mc.options.leftKey.setPressed(g >= 210);
        }
        if (g == 190) {
            LOG.info("[SOWTEST] G sprint planting disabled: yaw={} (expected 0.00) x={} (expected 1.50) z={}", fmt(p.getYaw()), fmt(p.getX()), fmt(p.getZ()));
            held(false);
            mc.options.forwardKey.setPressed(false);
            SowingConfig.sweep = true;
            cmd(p, "tp @s 1.5 -60 6.5 0 30");
        }
        if (g == 230) {
            LOG.info("[SOWTEST] G strafing: x={} (should have moved left from 1.50) z={}", fmt(p.getX()), fmt(p.getZ()));
            held(false);
            mc.options.forwardKey.setPressed(false);
            mc.options.leftKey.setPressed(false);
        }
        if (g == 240) {
            LOG.info("[SOWTEST] Done");
            cmd(p, "stop");
            done = true;
        }
    }

    private void stepCrops(MinecraftClient mc, ClientPlayerEntity p) throws Exception {
        if (t == 20) {
            cmd(p, "gamerule randomTickSpeed 0");
            cmd(p, "gamemode survival");
            cmd(p, "clear @s");
            cmd(p, "tp @s 1.5 -60 6.5 0 30");
            cmd(p, "fill 0 -60 6 3 -60 45 air");
            cmd(p, "fill 0 -61 6 3 -61 45 farmland");
        }
        if (t >= 25 && t < 65) {
            for (int x = 0; x <= 3; x++) {
                if (random.nextBoolean()) {
                    cmd(p, "setblock " + x + " -60 " + (t - 19) + " potatoes[age=" + (2 + random.nextInt(2)) + "]");
                }
            }
        }
        if (t == 66) {
            cmd(p, "item replace entity @s hotbar.0 with potato 20");
            cmd(p, "item replace entity @s weapon.offhand with potato 20");
            cmd(p, "item replace entity @s inventory.0 with potato 64");
            cmd(p, "item replace entity @s inventory.1 with potato 64");
            p.getInventory().selectedSlot = 0;
        }
        if (t == 85) {
            LOG.info("[SOWTEST] H start: {} plots already planted", strip(mc));
        }
        if (t >= 85 && sweepEnd < 0) {
            held(true);
            mc.options.forwardKey.setPressed(true);
            mc.options.sprintKey.setPressed(true);
            if (mc.currentScreen != null) {
                screenTicks++;
            }
            if (p.getZ() >= 46.5 || t >= 585) {
                sweepEnd = t;
                held(false);
                mc.options.forwardKey.setPressed(false);
                mc.options.sprintKey.setPressed(false);
            }
        }
        if (sweepEnd > 0 && t == sweepEnd + 15) {
            LOG.info("[SOWTEST] H result: {}s, filled {} of 160, ticks with a screen open {}, main hand {}, offhand {}",
                    fmt((sweepEnd - 85) / 20.0), strip(mc), screenTicks, p.getMainHandStack(), p.getOffHandStack());
            ScreenshotRecorder.saveScreenshot(mc.runDirectory, mc.getFramebuffer(), text -> { });
            cmd(p, "stop");
            done = true;
        }
    }

    private void stepPatch(MinecraftClient mc, ClientPlayerEntity p) throws Exception {
        if (t == 20) {
            cmd(p, "gamerule randomTickSpeed 0");
            cmd(p, "gamemode survival");
        }
        if (t == 10) {
            tickCost = new DoubleSummaryStatistics();
        }
        if (t == 29) {
            LOG.info("[SOWTEST] Cost without potatoes: average {}us per tick", fmt(tickCost.getAverage()));
        }
        if (t < 30) {
            return;
        }
        if (round == 0 && trial == 0 && "jump".equals(System.getenv("SOWTEST"))) {
            trial = 5;
        }
        int last = trial < 5 ? 4 : 8;
        round++;
        int patches = trial < 3 ? 1 : 20;
        boolean empty = trial == 4 || trial == 8;
        int cellsTotal = 16 * patches;
        if (round == 1) {
            cmd(p, "tp @s 1.5 -60 6.5 20 30");
            cmd(p, "fill 0 -60 6 3 -60 85 air");
            cmd(p, "fill 0 -61 6 3 -61 85 grass_block");
            cmd(p, "fill -3 -58 3 6 -58 90 " + (trial == 6 ? "glass" : "air"));
            cmd(p, "fill 0 -61 6 3 -61 " + (5 + 4 * patches) + " farmland");
            cmd(p, "clear @s");
            cmd(p, "item replace entity @s hotbar.0 with potato " + (empty ? 64 : 20));
            cmd(p, "item replace entity @s weapon.offhand with potato " + (empty ? 64 : 20));
            for (int i = 0; i < 4; i++) {
                cmd(p, "item replace entity @s inventory." + i + " with potato 64");
            }
            p.getInventory().selectedSlot = 0;
            filledAt = -1;
            sweepEnd = -1;
        }
        if (!empty && round >= 3 && round < 3 + patches) {
            List<Integer> cells = new ArrayList<>();
            for (int i = 0; i < 16; i++) {
                cells.add(i);
            }
            Collections.shuffle(cells, random);
            for (int i : cells.subList(3, 16)) {
                cmd(p, "setblock " + i % 4 + " -60 " + (6 + 4 * (round - 3) + i / 4) + " potatoes[age=" + (2 + random.nextInt(2)) + "]");
            }
        }
        if (System.getenv("SOWREC") != null) {
            if (round == 27) {
                mc.inGameHud.getChatHud().clear(true);
            }
            if (round >= 30) {
                ScreenshotRecorder.saveScreenshot(mc.runDirectory, String.format("rec_%04d.png", frames++),
                        mc.getFramebuffer(), text -> { });
            }
        }
        if (round == 35) {
            mark = count(mc, patches);
            viewTurn = new DoubleSummaryStatistics();
            lookTurn = new DoubleSummaryStatistics();
            tickCost = new DoubleSummaryStatistics();
            drawCost = new DoubleSummaryStatistics();
        }
        if (round >= 35 && sweepEnd < 0) {
            held(true);
            mc.options.forwardKey.setPressed(true);
            mc.options.sprintKey.setPressed(true);
            mc.options.jumpKey.setPressed(trial >= 5);
            int cycle = (round - 35) % 60;
            mc.options.leftKey.setPressed(trial == 7 && cycle >= 20 && cycle < 25);
            mc.options.rightKey.setPressed(trial == 7 && cycle >= 40 && cycle < 45);
            if (filledAt < 0 && count(mc, patches) == cellsTotal) {
                filledAt = round - 35;
            }
            if (p.getZ() >= 6.5 + 4 * patches || round > 700) {
                sweepEnd = round;
                LOG.info("[SOWTEST] Cost run {}: per tick average {}us max {}us, per frame average {}us max {}us ({}fps)", trial + 1,
                        fmt(tickCost.getAverage()), fmt(tickCost.getMax()), fmt(drawCost.getAverage()), fmt(drawCost.getMax()),
                        mc.getCurrentFps());
                LOG.info("[SOWTEST] Turn run {}: camera max {} deg per frame (total {} deg), aim max {} deg (total {} deg)", trial + 1,
                        fmt(viewTurn.getMax()), fmt(viewTurn.getSum()), fmt(lookTurn.getMax()), fmt(lookTurn.getSum()));
                held(false);
                mc.options.jumpKey.setPressed(false);
                mc.options.leftKey.setPressed(false);
                mc.options.rightKey.setPressed(false);
                mc.options.forwardKey.setPressed(false);
                mc.options.sprintKey.setPressed(false);
            }
        }
        if (sweepEnd > 0 && round == sweepEnd + 8) {
            StringBuilder missed = new StringBuilder();
            int empties = 0;
            int trampled = 0;
            for (BlockPos pos : BlockPos.iterate(0, FARM_Y, 6, 3, FARM_Y, 5 + 4 * patches)) {
                if (!mc.world.getBlockState(pos).isOf(Blocks.FARMLAND)) {
                    trampled++;
                } else if (mc.world.getBlockState(pos.up()).isAir()) {
                    empties++;
                    missed.append("(").append(pos.getX()).append(',').append(pos.getZ()).append(") ");
                }
            }
            LOG.info("[SOWTEST] P run {}: of {} empty plots missed {} {}, trampled {}, finished in {} ticks ({} plots/s)", trial + 1,
                    cellsTotal - (int) mark, empties, missed, trampled, sweepEnd - 35, fmt(80.0 * patches / (sweepEnd - 35)));
            round = 0;
            if (++trial > last) {
                cmd(p, "stop");
                done = true;
            }
        }
    }

    private static int count(MinecraftClient mc, int patches) {
        int n = 0;
        for (int z = 6; z < 6 + 4 * patches; z++) {
            for (int x = 0; x <= 3; x++) {
                if (mc.world.getBlockState(new BlockPos(x, FARM_Y + 1, z)).isOf(Blocks.POTATOES)) {
                    n++;
                }
            }
        }
        return n;
    }

    private void stepGui(MinecraftClient mc, ClientPlayerEntity p) throws Exception {
        if (t == 20) {
            cmd(p, "gamerule randomTickSpeed 0");
            cmd(p, "gamemode survival");
            cmd(p, "clear @s");
            cmd(p, "tp @s 3.5 -60 6.5 0 30");
            cmd(p, "fill 0 -60 6 9 -60 85 air");
            cmd(p, "fill 0 -61 6 9 -61 85 grass_block");
            cmd(p, "fill 0 -61 6 7 -61 25 farmland");
            for (int i = 0; i < 4; i++) {
                cmd(p, "item replace entity @s hotbar." + i + " with potato 64");
            }
            p.getInventory().selectedSlot = 0;
        }
        if (t == 40 || t == 60 || t == 230) {
            KeyBinding.onKeyPressed(InputUtil.fromTranslationKey("key.keyboard.o"));
        }
        if (t == 45) {
            LOG.info("[SOWTEST] U screen opened by key: {}", mc.currentScreen);
            shot(mc, "gui_default.png");
            click(mc, "Enabled", 0.5);
        }
        if (t == 48) {
            mc.currentScreen.close();
        }
        if (t == 55) {
            LOG.info("[SOWTEST] U mod disabled (expected false): {}, {} empty plots listed (expected 0)", SowingConfig.enabled, highlighted().size());
        }
        if (t == 65) {
            LOG.info("[SOWTEST] U reopened while disabled: {}", mc.currentScreen);
            click(mc, "Enabled", 0.5);
            click(mc, "Planting Width", 0.97);
            click(mc, "Search Range", 0.97);
            click(mc, "Empty Plot Counter", 0.5);
            for (Element element : mc.currentScreen.children()) {
                if (element instanceof TextFieldWidget field) {
                    field.setText("/sellall CARROT");
                }
            }
        }
        if (t == 68) {
            shot(mc, "gui_changed.png");
        }
        if (t == 70) {
            mc.currentScreen.close();
        }
        if (t == 80) {
            LOG.info("[SOWTEST] U changed values: enabled {}, width {} (expected 6), range {} (expected 10), counter {} (expected false), command {}",
                    SowingConfig.enabled, SowingConfig.width, SowingConfig.range, SowingConfig.showCount, SowingConfig.sellCommand);
            LOG.info("[SOWTEST] U saved file: {}", Files.readAllLines(FabricLoader.getInstance().getConfigDir().resolve("sowing.properties")));
            shot(mc, "gui_field.png");
        }
        if (t >= 85 && p.getZ() < 26.5 && t < 225) {
            held(true);
            mc.options.forwardKey.setPressed(true);
            mc.options.sprintKey.setPressed(true);
        } else if (t >= 85) {
            held(false);
            mc.options.forwardKey.setPressed(false);
            mc.options.sprintKey.setPressed(false);
        }
        if (t == 228) {
            StringBuilder columns = new StringBuilder();
            for (int x = 0; x <= 7; x++) {
                int n = 0;
                for (int z = 6; z <= 25; z++) {
                    n += mc.world.getBlockState(new BlockPos(x, FARM_Y + 1, z)).isOf(Blocks.POTATOES) ? 1 : 0;
                }
                columns.append(n).append(' ');
            }
            LOG.info("[SOWTEST] U width 6: planted per column {}(expected 20 each across 6 columns), missed {}", columns, missing(mc, 5, 25));
        }
        if (t == 235) {
            click(mc, "Reset to Defaults", 0.5);
        }
        if (t == 238) {
            shot(mc, "gui_reset.png");
            LOG.info("[SOWTEST] U defaults: width {} range {} counter {} command {}", SowingConfig.width, SowingConfig.range,
                    SowingConfig.showCount, SowingConfig.sellCommand);
        }
        if (t == 242) {
            mc.currentScreen.close();
        }
        if (t == 250) {
            cmd(p, "stop");
            done = true;
        }
    }

    private static String missing(MinecraftClient mc, int maxX, int maxZ) {
        StringBuilder list = new StringBuilder();
        for (BlockPos pos : BlockPos.iterate(0, FARM_Y + 1, 6, maxX, FARM_Y + 1, maxZ)) {
            if (!mc.world.getBlockState(pos).isOf(Blocks.POTATOES)) {
                list.append('(').append(pos.getX()).append(',').append(pos.getZ()).append(") ");
            }
        }
        return list.toString();
    }

    private static void shot(MinecraftClient mc, String name) {
        ScreenshotRecorder.saveScreenshot(mc.runDirectory, name, mc.getFramebuffer(), text -> { });
    }

    private static void click(MinecraftClient mc, String name, double at) {
        for (Element element : List.copyOf(mc.currentScreen.children())) {
            if (element instanceof ClickableWidget widget && widget.getMessage().getString().startsWith(name)) {
                double x = widget.getX() + widget.getWidth() * at;
                double y = widget.getY() + 10;
                mc.currentScreen.mouseClicked(x, y, 0);
                mc.currentScreen.mouseReleased(x, y, 0);
                return;
            }
        }
        throw new IllegalStateException("Widget not found: " + name);
    }

    private void stepSell(MinecraftClient mc, ClientPlayerEntity p) throws Exception {
        String[] names = {
            "one free slot (expected 0)", "full, empty offhand (expected 1, offhand 64)", "still full after selling (expected 1)",
            "totem in offhand (expected 1, totem kept)", "only one potato stack (expected 0)", "setting off (expected 0)", "10 in offhand (expected 1, offhand 64)",
            "while sprint planting (expected 1, 160 planted)"};
        if (t == 20) {
            cmd(p, "gamerule randomTickSpeed 0");
            cmd(p, "gamemode survival");
        }
        if (t < 30) {
            return;
        }
        if (round == 0) {
            boolean run = trial == 7;
            SowingConfig.sell = false;
            simulateSale = trial != 2;
            cmd(p, "clear @s");
            cmd(p, "tp @s 1.5 -60 6.5 0 30");
            cmd(p, "fill 0 -60 6 3 -60 45 air");
            cmd(p, "fill 0 -61 6 3 -61 45 " + (run ? "farmland" : "grass_block"));

            if (run) {
                simulateSale = false;
            }
        }
        if (round == 6) {
            for (int i = 0; i < 36; i++) {
                boolean potato = trial == 4 ? i == 12 : i >= 5 && i < 20;
                if (!(trial == 0 && i == 35)) {
                    cmd(p, "item replace entity @s container." + i + " with " + (potato ? "potato 64" : "cobblestone 64"));
                }
            }
            String off = trial == 2 ? "potato 64" : trial == 3 ? "totem_of_undying" : trial == 6 ? "potato 10" : "air";
            cmd(p, "item replace entity @s weapon.offhand with " + off);
            p.getInventory().selectedSlot = 5;
        }
        round++;
        if (round == 20) {
            sells = 0;
            SowingConfig.sell = trial != 5;
        }
        if (trial == 7 && round >= 20 && p.getZ() < 46.5) {
            held(true);
            mc.options.forwardKey.setPressed(true);
            mc.options.sprintKey.setPressed(true);
        } else if (trial == 7) {
            held(false);
            mc.options.forwardKey.setPressed(false);
            mc.options.sprintKey.setPressed(false);
        }
        if (round == (trial == 7 ? 230 : 60)) {
            int totems = 0;
            int potatoes = 0;
            for (ItemStack stack : p.getInventory().main) {
                totems += stack.isOf(Items.TOTEM_OF_UNDYING) ? 1 : 0;
                potatoes += stack.isOf(Items.POTATO) ? stack.getCount() : 0;
            }
            LOG.info("[SOWTEST] S {}: commands {}, offhand {}, potatoes {}, totems {}, screen {}{}", names[trial], sells,
                    p.getOffHandStack(), potatoes, totems, mc.currentScreen, trial == 7 ? ", planted " + strip(mc) + ", missed " + missing(mc, 3, 45) : "");
            round = 0;
            if (++trial == names.length) {
                cmd(p, "stop");
                done = true;
            }
        }
    }

    private static String fmt(double value) {
        return String.format("%.2f", value);
    }

    private static int strip(MinecraftClient mc) {
        int n = 0;
        for (int z = 6; z <= 45; z++) {
            for (int x = 0; x <= 3; x++) {
                if (mc.world.getBlockState(new BlockPos(x, FARM_Y + 1, z)).isOf(Blocks.POTATOES)) {
                    n++;
                }
            }
        }
        return n;
    }

    private static void held(boolean value) throws Exception {
        Field field = SowingClient.class.getDeclaredField("testHeld");
        field.setAccessible(true);
        field.set(null, value);
    }

    private static void cmd(ClientPlayerEntity p, String command) {
        p.networkHandler.sendChatCommand(command);
    }

    private static void lookAt(ClientPlayerEntity p, int bx, int bz) {
        double dx = bx + 0.5 - p.getX();
        double dy = FARM_Y + 0.9375 - (p.getY() + EYE);
        double dz = bz + 0.5 - p.getZ();
        p.setYaw((float) Math.toDegrees(-Math.atan2(dx, dz)));
        p.setPitch((float) Math.toDegrees(-Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
    }

    private static int planted(MinecraftClient mc, int z) {
        int n = 0;
        for (int x = -3; x <= 3; x++) {
            if (mc.world.getBlockState(new BlockPos(x, FARM_Y + 1, z)).isOf(Blocks.POTATOES)) {
                n++;
            }
        }
        return n;
    }

    private static List<?> highlighted() throws Exception {
        for (ClientModInitializer mod : FabricLoader.getInstance().getEntrypoints("client", ClientModInitializer.class)) {
            if (mod instanceof SowingClient) {
                Field field = SowingClient.class.getDeclaredField("emptyFarmland");
                field.setAccessible(true);
                return (List<?>) field.get(mod);
            }
        }
        throw new IllegalStateException("SowingClient not found");
    }
}
