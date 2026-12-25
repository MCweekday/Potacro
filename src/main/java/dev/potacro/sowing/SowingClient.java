package dev.potacro.sowing;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.input.Input;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import org.lwjgl.glfw.GLFW;

public class SowingClient implements ClientModInitializer {
    private static final int RANGE_V = 2;
    private static final int SCAN_INTERVAL = 2;
    private static final int OFFHAND_SWAP_BUTTON = 40;
    private static final double SWEEP_REACH = 4.4;
    private static final float SWEEP_MAX_TURN = 85.0f;
    private static final double[] AIM_POINTS = {0.5, 0.15, 0.85};
    private static final int JUMP_MAX_EMPTY = 10;
    private static final int JUMP_INTERVAL = 10;
    private static final double TICK_NANOS = 50_000_000.0;
    private static final double EASY_TURN = 12.0;

    private static final KeyBinding CONFIG_KEY = new KeyBinding(
            "key.sowing.config", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_O, "key.categories.sowing");

    private static SowingClient instance;
    private static Boolean testHeld;

    private final List<BlockPos> emptyFarmland = new ArrayList<>();
    private int scanTimer;

    private boolean heldPotato;
    private boolean mainUsed;
    private boolean offUsed;
    private boolean dragging;

    private int refillStage;
    private boolean refillMain;
    private boolean refillOff;

    private int sellStage;
    private boolean sellReady = true;

    private boolean sweeping;
    private boolean sweepSprint;
    private double speedScale = 1.0;
    private float axisYaw;
    private int forwardX;
    private int forwardZ;
    private int sideX;
    private int sideZ;
    private double sideLo;
    private double sideHi;
    private int farmY;

    private boolean turning;
    private boolean returning;
    private long turnStart;
    private int turnTicks;
    private float fromYaw;
    private float fromPitch;
    private float toYaw;
    private float toPitch;
    private float basePitch;

    private BlockPos target;
    private boolean aimReady;
    private double lastSide;
    private BlockPos lastClicked;
    private int sameTargetTries;
    private final Set<BlockPos> skipped = new HashSet<>();

    private boolean jumpNow;
    private int jumpWait;

    @Override
    public void onInitializeClient() {
        instance = this;
        SowingConfig.load();
        KeyBindingHelper.registerKeyBinding(CONFIG_KEY);
        ClientTickEvents.START_CLIENT_TICK.register(this::beforeTick);
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        WorldRenderEvents.BEFORE_DEBUG_RENDER.register(this::renderHighlights);
        HudRenderCallback.EVENT.register(this::renderCount);
    }

    private void tick(MinecraftClient mc) {
        ClientPlayerEntity player = mc.player;
        if (player == null || mc.world == null || mc.interactionManager == null) {
            emptyFarmland.clear();
            heldPotato = false;
            dragging = false;
            sweeping = false;
            sellStage = 0;
            turning = false;
            returning = false;
            return;
        }

        while (CONFIG_KEY.wasPressed()) {
            if (mc.currentScreen == null) {
                mc.setScreen(new SowingConfigScreen(null));
            }
        }
        if (!SowingConfig.enabled) {
            emptyFarmland.clear();
            heldPotato = false;
            dragging = false;
            refillStage = 0;
            sellStage = 0;
            endSweep(player);
            return;
        }
        boolean screenOpen = mc.currentScreen != null;

        if (refillStage == 0) {
            sellStep(mc, player);
            screenOpen = mc.currentScreen != null;
        }

        if (SowingConfig.refill && refillStage == 0 && sellStage == 0 && heldPotato && !screenOpen && !holdingPotato(player)) {
            refillMain = mainUsed && player.getMainHandStack().isEmpty();
            refillOff = offUsed && player.getOffHandStack().isEmpty();
            if (refillMain || refillOff) {
                refillStage = 1;
            }
        }
        if (refillStage != 0) {
            refillStep(mc, player);
        }

        screenOpen = mc.currentScreen != null;

        boolean holding = holdingPotato(player);
        heldPotato = holding && !screenOpen;
        ItemStack main = player.getMainHandStack();
        ItemStack off = player.getOffHandStack();
        mainUsed = main.isOf(Items.POTATO) || (mainUsed && main.isEmpty());
        offUsed = off.isOf(Items.POTATO) || (offUsed && off.isEmpty());

        if (!(player.input instanceof SweepInput)) {
            player.input = new SweepInput(mc.options, this);
        }

        if (!holding && refillStage == 0 && sellStage == 0) {
            emptyFarmland.clear();
            dragging = false;
            mainUsed = false;
            offUsed = false;
            endSweep(player);
            return;
        }
        if (!SowingConfig.showBoxes && !SowingConfig.showCount) {
            emptyFarmland.clear();
        } else if (holding && scanTimer++ % SCAN_INTERVAL == 0) {
            scan(mc.world, player.getBlockPos());
        }

        boolean refilling = refillStage != 0 || sellStage != 0;
        boolean useDown = (!screenOpen || refilling) && useHeld(mc);
        if (SowingConfig.sweep && useDown && (mc.options.forwardKey.isPressed() || (sweeping && refilling))
                && (sweeping || startSweep(mc, player))) {
            mc.options.useKey.setPressed(false);
            dragging = false;
            sweepTick(mc, player, holding && !screenOpen);
        } else if (useDown && holding) {
            endSweep(player);

            mc.options.useKey.setPressed(false);

            if (dragging && !screenOpen) {
                KeyBinding.onKeyPressed(KeyBindingHelper.getBoundKeyOf(mc.options.useKey));
            }
            dragging = true;
        } else {
            dragging = false;
            endSweep(player);
        }
    }

    private void endSweep(ClientPlayerEntity player) {
        if (sweeping) {
            sweeping = false;
            speedScale = 1.0;
            returning = true;
            turnTicks = 4;
        }
    }

    public static void onFrame() {
        SowingClient self = instance;
        ClientPlayerEntity player = MinecraftClient.getInstance().player;
        if (self == null || !self.turning || player == null) {
            return;
        }
        float progress = (float) Math.min(1.0, (System.nanoTime() - self.turnStart) / TICK_NANOS);
        player.setYaw(self.fromYaw + (self.toYaw - self.fromYaw) * progress);
        player.setPitch(self.fromPitch + (self.toPitch - self.fromPitch) * progress);
    }

    private void turnToward(ClientPlayerEntity player, float yaw, float pitch, int ticks) {
        fromYaw = player.getYaw();
        fromPitch = player.getPitch();
        toYaw = fromYaw + MathHelper.wrapDegrees(yaw - fromYaw) / ticks;
        toPitch = fromPitch + (pitch - fromPitch) / ticks;
        turnStart = System.nanoTime();
        turning = true;
    }

    private static double turnAngle(ClientPlayerEntity player, float yaw, float pitch) {
        return Math.hypot(MathHelper.wrapDegrees(yaw - player.getYaw()), pitch - player.getPitch());
    }

    private void beforeTick(MinecraftClient mc) {
        ClientPlayerEntity player = mc.player;
        if (player == null || mc.world == null) {
            return;
        }
        if (turning) {
            turning = false;
            player.setYaw(toYaw);
            player.setPitch(toPitch);
        }
        if (returning) {
            turnToward(player, axisYaw, basePitch, turnTicks);
            returning = --turnTicks > 0;
        }
        if (!sweeping || !aimReady || mc.currentScreen != null) {
            return;
        }
        BlockPos hit = lookedAt(mc.world, player, player.getEyePos(), player.getYaw(), player.getPitch());
        if (hit == null || !isEmptyFarmland(mc.world, hit) || skipped.contains(hit)) {
            return;
        }
        if (hit.equals(lastClicked)) {
            if (++sameTargetTries >= 3) {
                skipped.add(hit);
            }
        } else {
            lastClicked = hit;
            sameTargetTries = 0;
        }
        KeyBinding.onKeyPressed(KeyBindingHelper.getBoundKeyOf(mc.options.useKey));
    }

    private boolean startSweep(MinecraftClient mc, ClientPlayerEntity player) {
        BlockPos below = BlockPos.ofFloored(player.getX(), player.getY() - 0.1, player.getZ());

        for (int i = 0; i < 2 && !mc.world.getBlockState(below).isOf(Blocks.FARMLAND); i++) {
            below = below.down();
        }
        if (!mc.world.getBlockState(below).isOf(Blocks.FARMLAND)) {
            return false;
        }
        farmY = below.getY();
        axisYaw = Math.round(MathHelper.wrapDegrees(player.getYaw()) / 90.0f) * 90.0f;
        double rad = Math.toRadians(axisYaw);
        forwardX = (int) Math.round(-Math.sin(rad));
        forwardZ = (int) Math.round(Math.cos(rad));
        sideX = -forwardZ;
        sideZ = forwardX;

        pickWindow(mc, below);
        sweepSprint = player.isSprinting() || mc.options.sprintKey.isPressed();
        speedScale = 1.0;
        jumpNow = false;
        jumpWait = 0;
        lastClicked = null;
        target = null;
        if (!returning) {
            basePitch = player.getPitch();
        }
        returning = false;
        skipped.clear();
        sweeping = true;
        return true;
    }

    private void pickWindow(MinecraftClient mc, BlockPos below) {
        double mySide = (below.getX() + 0.5) * sideX + (below.getZ() + 0.5) * sideZ;
        int bestCount = -1;
        int width = SowingConfig.width;
        for (int i = 0; i < width; i++) {
            int offset = -(width - 1) / 2 + (i % 2 == 1 ? -(i + 1) / 2 : i / 2);
            int count = 0;
            for (int side = offset; side < offset + width; side++) {
                for (int ahead = 0; ahead <= 3; ahead++) {
                    BlockPos pos = below.add(sideX * side + forwardX * ahead, 0, sideZ * side + forwardZ * ahead);
                    if (isEmptyFarmland(mc.world, pos)) {
                        count += 100;
                    } else if (mc.world.getBlockState(pos).isOf(Blocks.FARMLAND)) {
                        count++;
                    }
                }
            }
            if (count > bestCount) {
                bestCount = count;
                sideLo = mySide + offset;
                sideHi = mySide + offset + width - 1;
            }
        }
        lastSide = mySide;
    }

    private void sweepTick(MinecraftClient mc, ClientPlayerEntity player, boolean ready) {
        jumpNow = false;
        aimReady = ready;
        if (jumpWait > 0) {
            jumpWait--;
        }
        if (!ready) {
            speedScale = 0.0;
            return;
        }
        if (sweepSprint && !player.isSprinting() && player.getHungerManager().getFoodLevel() > 6) {
            player.setSprinting(true);
        }
        BlockPos center = BlockPos.ofFloored(player.getX(), farmY, player.getZ());

        double mySide = player.getX() * sideX + player.getZ() * sideZ;
        if (mySide < sideLo - 0.5 || mySide > sideHi + 0.5) {
            pickWindow(mc, center);
        }
        if (mc.options.jumpKey.isPressed() && jumpWait == 0 && player.isOnGround()
                && lowCeiling(mc.world, player) && emptyAhead(mc.world, player) <= JUMP_MAX_EMPTY) {
            jumpNow = true;
            jumpWait = JUMP_INTERVAL;
            speedScale = 1.0;
            target = null;
            turnToward(player, axisYaw, player.getPitch(), 1);
            return;
        }

        Aim aim = target != null && isEmptyFarmland(mc.world, target) && !skipped.contains(target)
                ? aimAt(mc.world, player, target) : null;
        if (aim == null) {
            target = nextTarget(mc.world, player, center);
            if (target == null) {
                speedScale = 1.0;
                turnToward(player, axisYaw, basePitch, turnTicks(turnAngle(player, axisYaw, basePitch), 8));
                return;
            }
            aim = aimAt(mc.world, player, target);

            int share = 25 / (emptyAhead(mc.world, player) + 1);
            int beforePassing = (int) ((ahead(player, target) - 0.8) / 0.28);
            turnTicks = turnTicks(turnAngle(player, aim.yaw, aim.pitch), Math.min(share, beforePassing));
        }
        turnToward(player, aim.yaw, aim.pitch, turnTicks);
        turnTicks = Math.max(1, turnTicks - 1);
        double ahead = ahead(player, target);
        speedScale = ahead >= 1.8 ? 1.0 : ahead >= 1.2 ? 0.75 : ahead >= 0.6 ? 0.5 : 0.3;
    }

    private static int turnTicks(double angle, int most) {
        return Math.max(1, Math.min(most, (int) Math.ceil(angle / EASY_TURN)));
    }

    private double ahead(ClientPlayerEntity player, BlockPos pos) {
        return (pos.getX() + 0.5 - player.getX()) * forwardX + (pos.getZ() + 0.5 - player.getZ()) * forwardZ;
    }

    private BlockPos nextTarget(World world, ClientPlayerEntity player, BlockPos center) {
        BlockPos best = null;
        double bestRow = 0, bestSideGap = 0, bestSide = 0;
        for (BlockPos pos : BlockPos.iterate(center.add(-5, 0, -5), center.add(5, 0, 5))) {
            if (!isEmptyFarmland(world, pos) || skipped.contains(pos)) {
                continue;
            }
            double side = (pos.getX() + 0.5) * sideX + (pos.getZ() + 0.5) * sideZ;
            if (side < sideLo - 0.01 || side > sideHi + 0.01) {
                continue;
            }
            double row = ahead(player, pos);
            double sideGap = Math.abs(side - lastSide);
            if (best != null && (row > bestRow + 0.01 || (row > bestRow - 0.01 && sideGap >= bestSideGap))) {
                continue;
            }

            if (aimAt(world, player, pos) != null) {
                best = pos.toImmutable();
                bestRow = row;
                bestSideGap = sideGap;
                bestSide = side;
            }
        }
        if (best != null) {
            lastSide = bestSide;
        }
        return best;
    }

    private boolean lowCeiling(World world, ClientPlayerEntity player) {
        BlockPos above = BlockPos.ofFloored(player.getX(), farmY + 3, player.getZ());
        for (int ahead = 0; ahead <= 4; ahead++) {
            for (int side = -1; side <= 1; side++) {
                BlockPos pos = above.add(forwardX * ahead + sideX * side, 0, forwardZ * ahead + sideZ * side);
                VoxelShape shape = world.getBlockState(pos).getCollisionShape(world, pos);
                if (shape.isEmpty() || shape.getMin(Direction.Axis.Y) > 0) {
                    return false;
                }
            }
        }
        return true;
    }

    private int emptyAhead(World world, ClientPlayerEntity player) {
        double row = Math.floor(player.getX() * forwardX + player.getZ() * forwardZ) + 0.5;
        int count = 0;
        for (int ahead = 0; ahead <= 6; ahead++) {
            for (double side = sideLo; side < sideHi + 0.5; side++) {
                double forward = row + ahead;
                if (isEmptyFarmland(world, BlockPos.ofFloored(
                        side * sideX + forward * forwardX, farmY, side * sideZ + forward * forwardZ))) {
                    count++;
                }
            }
        }
        return count;
    }

    private Aim aimAt(World world, ClientPlayerEntity player, BlockPos pos) {
        Vec3d eye = player.getEyePos();
        double dy = pos.getY() + 0.9375 - eye.y;
        double flat = Math.hypot(pos.getX() + 0.5 - eye.x, pos.getZ() + 0.5 - eye.z);
        if (Math.hypot(flat, dy) > SWEEP_REACH) {
            return null;
        }
        if (flat < 0.6) {
            float pitch = (float) Math.toDegrees(-Math.atan2(dy, flat));
            if (pos.equals(lookedAt(world, player, eye, player.getYaw(), pitch))) {
                return new Aim(player.getYaw(), pitch);
            }
        }
        for (double px : AIM_POINTS) {
            for (double pz : AIM_POINTS) {
                double dx = pos.getX() + px - eye.x, dz = pos.getZ() + pz - eye.z;
                double pointFlat = Math.sqrt(dx * dx + dz * dz);
                float yaw = (float) Math.toDegrees(-Math.atan2(dx, dz));
                float pitch = (float) Math.toDegrees(-Math.atan2(dy, pointFlat));
                float turn = MathHelper.wrapDegrees(yaw - axisYaw);
                if (Math.abs(turn) <= SWEEP_MAX_TURN && pos.equals(lookedAt(world, player, eye, yaw, pitch))) {
                    return new Aim(yaw, pitch);
                }
            }
        }
        return null;
    }

    private static BlockPos lookedAt(World world, ClientPlayerEntity player, Vec3d eye, float yaw, float pitch) {
        BlockHitResult hit = world.raycast(new RaycastContext(eye,
                eye.add(Vec3d.fromPolar(pitch, yaw).multiply(SWEEP_REACH)),
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, player));
        return hit.getType() == HitResult.Type.BLOCK && hit.getSide() == Direction.UP ? hit.getBlockPos().toImmutable() : null;
    }

    void redirectMovement(Input input) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity player = mc.player;
        if (player == null) {
            return;
        }

        if (!sweeping && !(heldPotato && SowingConfig.enabled && SowingConfig.sweep && mc.currentScreen == null
                && mc.options.forwardKey.isPressed() && useHeld(mc) && startSweep(mc, player)) && !returning) {
            return;
        }
        if (sweeping) {
            input.jumping = jumpNow;
        }
        double turn = Math.toRadians(player.getYaw() - axisYaw);
        double ahead = Math.max(input.movementForward, 0) * speedScale;
        double side = input.movementSideways;
        input.movementForward = (float) (ahead * Math.cos(turn) - side * Math.sin(turn));
        input.movementSideways = (float) (ahead * Math.sin(turn) + side * Math.cos(turn));
    }

    private static boolean useHeld(MinecraftClient mc) {
        if (testHeld != null) {
            return testHeld;
        }
        InputUtil.Key key = KeyBindingHelper.getBoundKeyOf(mc.options.useKey);
        long window = mc.getWindow().getHandle();
        if (key.getCategory() == InputUtil.Type.MOUSE) {
            return GLFW.glfwGetMouseButton(window, key.getCode()) == GLFW.GLFW_PRESS;
        }
        if (key.getCategory() == InputUtil.Type.KEYSYM && key.getCode() != GLFW.GLFW_KEY_UNKNOWN) {
            return InputUtil.isKeyPressed(window, key.getCode());
        }
        return false;
    }

    private static boolean holdingPotato(ClientPlayerEntity player) {
        return player.getMainHandStack().isOf(Items.POTATO) || player.getOffHandStack().isOf(Items.POTATO);
    }

    private static int findPotato(PlayerInventory inventory) {
        for (int i = 0; i < inventory.main.size(); i++) {
            if (i != inventory.selectedSlot && inventory.main.get(i).isOf(Items.POTATO)) {
                return i;
            }
        }
        return -1;
    }

    private void refillStep(MinecraftClient mc, ClientPlayerEntity player) {
        PlayerInventory inventory = player.getInventory();
        switch (refillStage) {
            case 1 -> {
                refillStage = 0;
                int slot = findPotato(inventory);
                if (slot < 0) {
                    return;
                }
                if (refillMain && PlayerInventory.isValidHotbarIndex(slot)) {
                    inventory.selectedSlot = slot;
                } else if (mc.interactionManager.hasCreativeInventory()) {
                    if (refillMain) {
                        mc.interactionManager.pickFromInventory(slot);
                    }
                } else {
                    KeyBinding.onKeyPressed(KeyBindingHelper.getBoundKeyOf(mc.options.inventoryKey));
                    refillStage = 2;
                }
            }
            case 2 -> {
                refillStage = 0;
                if (!(mc.currentScreen instanceof InventoryScreen)) {
                    return;
                }
                if (refillMain) {
                    swapPotato(mc, player, inventory.selectedSlot);
                }
                if (refillOff) {
                    swapPotato(mc, player, OFFHAND_SWAP_BUTTON);
                }
                refillStage = 3;
            }
            default -> {
                refillStage = 0;
                if (mc.currentScreen instanceof InventoryScreen) {
                    mc.currentScreen.close();
                }
            }
        }
    }

    private static void swapPotato(MinecraftClient mc, ClientPlayerEntity player, int button) {
        int slot = findPotato(player.getInventory());
        if (slot >= 0) {
            clickSwap(mc, player, slot, button);
        }
    }

    private static void clickSwap(MinecraftClient mc, ClientPlayerEntity player, int slot, int button) {
        int slotId = PlayerInventory.isValidHotbarIndex(slot) ? slot + 36 : slot;
        mc.interactionManager.clickSlot(player.playerScreenHandler.syncId, slotId, button, SlotActionType.SWAP, player);
    }

    private void sellStep(MinecraftClient mc, ClientPlayerEntity player) {
        PlayerInventory inventory = player.getInventory();
        switch (sellStage) {
            case 0 -> {
                if (inventory.getEmptySlot() >= 0) {
                    sellReady = true;
                    return;
                }
                if (!SowingConfig.sell || SowingConfig.sellCommand.isBlank() || !sellReady || mc.currentScreen != null
                        || mc.interactionManager.hasCreativeInventory()) {
                    return;
                }
                int stacks = 0;
                for (ItemStack stack : inventory.main) {
                    if (stack.isOf(Items.POTATO)) {
                        stacks++;
                    }
                }
                if (!offhandNeedsPotato(player)) {
                    sellStage = stacks > 0 ? 3 : 0;
                } else if (stacks > 1) {
                    KeyBinding.onKeyPressed(KeyBindingHelper.getBoundKeyOf(mc.options.inventoryKey));
                    sellStage = 1;
                }
            }
            case 1 -> {
                sellStage = 0;
                if (mc.currentScreen instanceof InventoryScreen) {
                    int slot = largestPotato(inventory);
                    if (slot >= 0) {
                        clickSwap(mc, player, slot, OFFHAND_SWAP_BUTTON);
                    }
                    sellStage = 2;
                }
            }
            case 2 -> {
                sellStage = 3;
                if (mc.currentScreen instanceof InventoryScreen) {
                    mc.currentScreen.close();
                }
            }
            default -> {
                sellStage = 0;
                sellReady = false;

                if (player.getOffHandStack().isOf(Items.POTATO)) {
                    player.networkHandler.sendChatCommand(SowingConfig.sellCommand.strip().replaceFirst("^/", ""));
                }
            }
        }
    }

    private static boolean offhandNeedsPotato(ClientPlayerEntity player) {
        ItemStack off = player.getOffHandStack();
        int slot = largestPotato(player.getInventory());
        return slot >= 0 && player.getInventory().main.get(slot).getCount() > (off.isOf(Items.POTATO) ? off.getCount() : 0);
    }

    private static int largestPotato(PlayerInventory inventory) {
        int best = -1;
        for (int i = 0; i < inventory.main.size(); i++) {
            ItemStack stack = inventory.main.get(i);
            if (stack.isOf(Items.POTATO) && (best < 0 || stack.getCount() > inventory.main.get(best).getCount())) {
                best = i;
            }
        }
        return best;
    }

    private void scan(World world, BlockPos center) {
        int range = SowingConfig.range;
        emptyFarmland.clear();
        for (BlockPos pos : BlockPos.iterate(center.add(-range, -RANGE_V, -range),
                center.add(range, RANGE_V, range))) {
            if (isEmptyFarmland(world, pos)) {
                emptyFarmland.add(pos.toImmutable());
            }
        }
    }

    private static boolean isEmptyFarmland(World world, BlockPos pos) {
        return world.getBlockState(pos).isOf(Blocks.FARMLAND) && world.getBlockState(pos.up()).isAir();
    }

    private void renderHighlights(WorldRenderContext context) {
        if (!SowingConfig.showBoxes || emptyFarmland.isEmpty() || context.consumers() == null) {
            return;
        }
        Vec3d cam = context.camera().getPos();
        VertexConsumer lines = context.consumers().getBuffer(RenderLayer.getLines());
        for (BlockPos pos : emptyFarmland) {
            double x = pos.getX() - cam.x;
            double y = pos.getY() - cam.y;
            double z = pos.getZ() - cam.z;
            WorldRenderer.drawBox(context.matrixStack(), lines,
                    x + 0.1, y + 0.9375, z + 0.1, x + 0.9, y + 0.96, z + 0.9,
                    1.0f, 0.85f, 0.2f, 1.0f);
        }
    }

    private void renderCount(DrawContext draw, float tickDelta) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!SowingConfig.showCount || emptyFarmland.isEmpty() || mc.options.hudHidden) {
            return;
        }
        String text = "Empty farmland nearby: " + emptyFarmland.size();
        int x = (draw.getScaledWindowWidth() - mc.textRenderer.getWidth(text)) / 2;
        int y = draw.getScaledWindowHeight() / 2 + 14;
        draw.drawTextWithShadow(mc.textRenderer, text, x, y, 0xFFD933);
    }

    private record Aim(float yaw, float pitch) {
    }
}
