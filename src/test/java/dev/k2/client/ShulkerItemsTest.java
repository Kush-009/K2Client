package dev.k2.client;

import java.util.Arrays;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

/** Exercise the actual Minecraft shulker classes, stack components and inventory scanner. */
public final class ShulkerItemsTest {
    public static void main(String[] args){
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        ItemStack[] slots=new ItemStack[37];
        Arrays.fill(slots,ItemStack.EMPTY);
        var job=new ShulkerPacking(Items.SAND,0,2,3456);
        var blue=new ItemStack(Items.BLUE_SHULKER_BOX);
        var renamed=blue.copy();
        renamed.set(DataComponents.CUSTOM_NAME,Component.literal("Storage"));
        renamed.set(DataComponents.CONTAINER,ItemContainerContents.EMPTY);
        assert InventoryJob.isBox(blue)&&InventoryJob.isBox(renamed);
        assert !ItemStack.isSameItemSameComponents(blue,renamed);
        assert job.sameStack(renamed,blue);
        slots[33]=renamed;
        slots[2]=new ItemStack(Items.SHULKER_BOX);
        slots[0]=new ItemStack(Items.CHEST);
        assert job.scanSlots(i->slots[i],(i,n)->true).complete();
        slots[2]=ItemStack.EMPTY;
        assert !job.scanSlots(i->slots[i],(i,n)->true).complete();
        slots[36]=new ItemStack(Items.RED_SHULKER_BOX);
        assert job.scanSlots(i->slots[i],(i,n)->true).complete();
        job.recordPickup(Items.BLUE_SHULKER_BOX,0,65);
        slots[33]=ItemStack.EMPTY;
        var packed=blue.copy();
        packed.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(
            new ItemStack(Items.SAND,64),new ItemStack(Items.SAND,1))));
        slots[8]=packed;
        assert job.scanSlots(i->slots[i],(i,n)->true).source()==8;
        var repacked=renamed.copy();
        repacked.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(
            new ItemStack(Items.SAND,1),ItemStack.EMPTY,new ItemStack(Items.SAND,64))));
        assert job.sameStack(packed,repacked);
        slots[8]=ItemStack.EMPTY;
        slots[26]=repacked;
        assert job.scanSlots(i->slots[i],(i,n)->true).source()==26;
        repacked.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(
            new ItemStack(Items.SAND,64),new ItemStack(Items.DIRT,1))));
        assert !job.scanSlots(i->slots[i],(i,n)->true).complete();
        assert !job.sameStack(packed,repacked);
        slots[26]=new ItemStack(Items.BLUE_SHULKER_BOX);
        assert !job.scanSlots(i->slots[i],(i,n)->true).complete();
        System.out.println("Passed real Minecraft item checks for renamed, moved, colored, empty, packed and mixed shulkers.");
    }
}
