package dev.voiceredstone;

import net.minecraft.commands.CommandSourceStack;

import java.util.function.Predicate;

final class FabricCompat {

    private FabricCompat() {
    }

    static Predicate<CommandSourceStack> requirement(Predicate<CommandSourceStack> check) {
        return check;
    }
}
