package ru.nexora.gameplay.ui;

import cn.nukkit.network.protocol.types.inventory.ContainerSlotType;
import cn.nukkit.network.protocol.types.inventory.itemstack.request.ItemStackRequestSlotData;
import cn.nukkit.network.protocol.types.inventory.itemstack.request.action.*;
import org.junit.jupiter.api.Test;
import java.util.function.IntUnaryOperator;
import static org.junit.jupiter.api.Assertions.*;

final class MenuInputTest {
    private static final IntUnaryOperator ITEMS=s->s==38?456:s==22?123:-1;
    private static ItemStackRequestSlotData at(ContainerSlotType t,int s,int id){return new ItemStackRequestSlotData(t,s,id,null);}
    private static ItemStackRequestSlotData chest(int s,int id){return at(ContainerSlotType.LEVEL_ENTITY,s,id);}
    private static ItemStackRequestSlotData cursor(int id){return at(ContainerSlotType.CURSOR,0,id);}
    @Test void touchTakeAndQuickMove(){
        assertEquals(38,MenuInput.select(new TakeAction(1,chest(38,456),cursor(0)),ITEMS,false,true));
        assertEquals(22,MenuInput.select(new TakeAction(1,chest(22,123),at(ContainerSlotType.HOTBAR,2,0)),ITEMS,false,true));
    }
    @Test void creativeAndDropActionsRemainSelectionNotMutation(){
        assertEquals(38,MenuInput.select(new DestroyAction(1,chest(38,456)),ITEMS,false,true));
        assertEquals(22,MenuInput.select(new DropAction(1,chest(22,123),false),ITEMS,false,true));
    }
    @Test void rejectStaleIdWrongContainerAndEmptySlot(){
        assertEquals(-1,MenuInput.select(new TakeAction(1,chest(38,999),cursor(0)),ITEMS,true,true));
        assertEquals(-1,MenuInput.select(new TakeAction(1,at(ContainerSlotType.INVENTORY,38,456),cursor(0)),ITEMS,true,true));
        assertEquals(-1,MenuInput.select(new TakeAction(1,chest(37,456),cursor(0)),ITEMS,true,true));
        assertEquals(-1,MenuInput.select(new TakeAction(1,chest(54,456),cursor(0)),ITEMS,true,true));
    }
    @Test void missingNetworkIdAllowedOnlyAfterReady(){
        assertEquals(-1,MenuInput.select(new TakeAction(1,chest(38,0),cursor(0)),ITEMS,false,true));
        assertEquals(38,MenuInput.select(new TakeAction(1,chest(38,0),cursor(0)),ITEMS,true,true));
    }
    @Test void rejectDepositsAndAllowEmptyCursorSwap(){
        assertEquals(38,MenuInput.select(new SwapAction(cursor(0),chest(38,456)),ITEMS,false,true));
        assertEquals(-1,MenuInput.select(new SwapAction(cursor(100),chest(38,456)),ITEMS,false,false));
        assertEquals(-1,MenuInput.select(new TakeAction(1,at(ContainerSlotType.HOTBAR,3,200),chest(38,456)),ITEMS,false,true));
    }
}
