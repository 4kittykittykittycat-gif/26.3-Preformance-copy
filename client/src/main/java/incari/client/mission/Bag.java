package incari.client.mission;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.phys.Vec3;

/**
 * The player's bag kept in order: what nobody has a use for any more goes, loose stacks are put together, what the
 * story can't do without always gets a place, and what's thrown down lies there until it's picked up again.
 * Server thread.
 */
final class Bag {

    /** The most of these that are any use, in all. */
    private static final Map<Item, Integer> MOST = Map.of(Items.WIND_CHARGE, 192, Items.ENDER_PEARL, 16, Items.TOTEM_OF_UNDYING, 4);
    /** What makes way for something the story needs, in this order. */
    private static final Item[] GIVES_WAY = {Items.WIND_CHARGE, Items.ENDER_PEARL, Items.TOTEM_OF_UNDYING};
    private static final String THROWN = "unstable_thrown";
    /** Further off than this, or this far below, what was thrown down comes back by itself. */
    private static final double LEFT = 28, BELOW = 14;

    private Bag() {}

    /** Loose stacks of the same thing put together, the fuller ones first; the hotbar stays as it's laid out. */
    private static void merge(Inventory bag) {
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            ItemStack into = bag.getItem(i);
            for (int j = i + 1; j < Inventory.INVENTORY_SIZE && !into.isEmpty() && into.getCount() < into.getMaxStackSize(); j++) {
                ItemStack from = bag.getItem(j);
                if (ItemStack.isSameItemSameComponents(into, from)) {
                    int moved = Math.min(from.getCount(), into.getMaxStackSize() - into.getCount());
                    into.grow(moved);
                    from.shrink(moved);
                    if (from.isEmpty()) {
                        bag.setItem(j, ItemStack.EMPTY);
                    }
                }
            }
        }
    }

    private static boolean sword(ItemStack stack) {
        return stack.is(ItemTags.SWORDS);
    }

    /** After a trade: the Law's gear no trader wants, what's been bettered, and more of anything than is any use, all go. */
    static void tidy(ServerPlayer player, Map<Item, Integer> wanted) {
        Inventory bag = player.getInventory();
        merge(bag);
        Map<Item, Integer> left = new java.util.HashMap<>(wanted), most = new java.util.HashMap<>(MOST);
        boolean better = false, axe = false, pick = false;
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            better |= bag.getItem(i).is(Items.NETHERITE_SWORD);
            pick |= bag.getItem(i).is(ItemTags.PICKAXES) && !MissionKit.isLawGear(bag.getItem(i));
        }
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            ItemStack stack = bag.getItem(i);
            if (stack.isEmpty()) {
                continue;
            }
            boolean go = false;
            Integer cap = most.get(stack.getItem());
            Equippable worn = stack.get(DataComponents.EQUIPPABLE);
            if (cap != null) {
                int keep = Math.min(cap, stack.getCount());
                most.put(stack.getItem(), cap - keep);
                stack.setCount(keep);
                go = keep == 0;
            } else if (MissionKit.isLawGear(stack)) {
                int want = left.getOrDefault(stack.getItem(), 0);
                left.put(stack.getItem(), want - stack.getCount());
                if (want <= 0) {
                    // An axe still opens shields and a pickaxe still digs: the first of each is worth its place.
                    boolean first = stack.is(ItemTags.AXES) && !axe || stack.is(ItemTags.PICKAXES) && !pick || sword(stack) && !better;
                    axe |= stack.is(ItemTags.AXES);
                    pick |= stack.is(ItemTags.PICKAXES);
                    better |= sword(stack);
                    go = !first;
                }
            } else if (stack.is(ItemTags.AXES)) {
                go = axe;
                axe = true;
            } else if (sword(stack) && !stack.is(Items.NETHERITE_SWORD)) {
                go = better;
                better = true;
            } else if (worn != null && worn.slot().isArmor() && !stack.is(Items.ELYTRA)) {
                go = !player.getItemBySlot(worn.slot()).isEmpty();
            }
            if (go) {
                bag.setItem(i, ItemStack.EMPTY);
                if (sword(stack) && i < Inventory.SELECTION_SIZE) {
                    // The better one takes its place in the hand.
                    for (int j = Inventory.SELECTION_SIZE; j < Inventory.INVENTORY_SIZE; j++) {
                        if (bag.getItem(j).is(Items.NETHERITE_SWORD)) {
                            bag.setItem(i, bag.getItem(j));
                            bag.setItem(j, ItemStack.EMPTY);
                            break;
                        }
                    }
                }
            }
        }
        player.inventoryMenu.broadcastChanges();
    }

    /**
     * A place in a full bag. Wind charges make way first, then pearls, then a totem, the smallest stack of each;
     * for something the story could do without, only where there's more than one stack of them.
     */
    static boolean room(ServerPlayer player, boolean must) {
        Inventory bag = player.getInventory();
        if (bag.getFreeSlot() < 0) {
            merge(bag);
        }
        for (Item item : GIVES_WAY) {
            if (bag.getFreeSlot() >= 0) {
                return true;
            }
            int least = -1, many = 0;
            for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
                if (bag.getItem(i).is(item)) {
                    many++;
                    least = least < 0 || bag.getItem(i).getCount() <= bag.getItem(least).getCount() ? i : least;
                }
            }
            if (least >= 0 && (must || many > 1 && item != Items.TOTEM_OF_UNDYING)) {
                bag.setItem(least, ItemStack.EMPTY);
            }
        }
        if (bag.getFreeSlot() < 0 && must) {
            // None of those left either: the last plain thing is put down beside them, not lost.
            for (int i = Inventory.INVENTORY_SIZE - 1; i >= 0; i--) {
                ItemStack stack = bag.getItem(i);
                if (!stack.isEnchanted() && !Prison.isBox(stack) && !MissionKit.isLawGear(stack) && !stack.is(Items.TNT) && !stack.is(Items.FLINT_AND_STEEL)) {
                    bag.setItem(i, ItemStack.EMPTY);
                    put(player, stack, Vec3.ZERO, 60);
                    break;
                }
            }
        }
        return bag.getFreeSlot() >= 0;
    }

    /** Whether the story stops without it: these come straight back to the hand. */
    static boolean needed(ItemStack stack, boolean prison) {
        return Prison.isBox(stack) || MissionKit.isQuestBook(stack) || MissionKit.isLawGear(stack)
                || prison && (stack.is(Items.TNT) || stack.is(Items.FLINT_AND_STEEL) || stack.is(ItemTags.PICKAXES));
    }

    private static final List<ItemEntity> DOWN = new ArrayList<>();

    /** Thrown down in front of the player, to lie there for as long as it takes. */
    static void put(ServerPlayer player, ItemStack stack, Vec3 speed, int delay) {
        ItemEntity item = new ItemEntity(player.level(), player.getX(), player.getEyeY() - 0.3, player.getZ(), stack.copy());
        item.setDeltaMovement(speed);
        item.setPickUpDelay(delay);
        item.setUnlimitedLifetime();
        item.setPermanentlyInvulnerable(true);
        item.addTag(THROWN);
        player.level().addFreshEntity(item);
        DOWN.add(item);
    }

    static void toss(ServerPlayer player, ItemStack stack) {
        put(player, stack, player.getLookAngle().scale(0.32).add(0, 0.1, 0), 30);
    }

    /** Whatever was left behind, or fell where nobody can get at it, or is lying there as a scene starts, is handed back. */
    static void tick(Mission mission, ServerLevel level, ServerPlayer player, boolean scene) {
        for (ItemEntity item : List.copyOf(DOWN)) {
            if (!item.isAlive() || item.level() != level) {
                if (item.getRemovalReason() == Entity.RemovalReason.UNLOADED_TO_CHUNK) {
                    mission.hand(player, item.getItem().copy());
                }
                DOWN.remove(item);
            } else if (scene || item.distanceToSqr(player) > LEFT * LEFT || player.getY() - item.getY() > BELOW) {
                DOWN.remove(item);
                ItemStack back = item.getItem().copy();
                item.discard();
                mission.hand(player, back);
            }
        }
    }

    static void forget() {
        DOWN.clear();
    }
}
