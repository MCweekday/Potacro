package dev.potacro.sowing;

import net.minecraft.client.input.KeyboardInput;
import net.minecraft.client.option.GameOptions;

final class SweepInput extends KeyboardInput {
    private final SowingClient owner;

    SweepInput(GameOptions options, SowingClient owner) {
        super(options);
        this.owner = owner;
    }

    @Override
    public void tick(boolean slowDown, float slowDownFactor) {
        super.tick(slowDown, slowDownFactor);
        owner.redirectMovement(this);
    }
}
