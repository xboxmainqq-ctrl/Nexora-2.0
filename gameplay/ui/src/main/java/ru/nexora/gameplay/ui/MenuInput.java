package ru.nexora.gameplay.ui;

import cn.nukkit.network.protocol.types.inventory.ContainerSlotType;
import cn.nukkit.network.protocol.types.inventory.itemstack.request.ItemStackRequestSlotData;
import cn.nukkit.network.protocol.types.inventory.itemstack.request.action.*;
import java.util.function.IntUnaryOperator;

/** Resolve selection only against the server's currently marked fake chest slots. Never move an item. */
final class MenuInput {
    private MenuInput(){}
    // Nonempty slots in our fake 54-slot inventory are the only legal selection targets.
    static int slot(ItemStackRequestSlotData data,IntUnaryOperator currentNetId,boolean allowMissingId){
        if(data==null||data.getContainer()!=ContainerSlotType.LEVEL_ENTITY||data.getSlot()<0||data.getSlot()>=54)return -1;
        int expected=currentNetId.applyAsInt(data.getSlot());
        if(expected<=0)return -1;
        int supplied=data.getStackNetworkId();
        if(supplied>0&&supplied!=expected)return -1;
        if(supplied<=0&&!allowMissingId)return -1;
        return data.getSlot();
    }
    static int select(ItemStackRequestAction action,IntUnaryOperator currentNetId,boolean allowMissingId,boolean cursorEmpty){
        if(action instanceof TransferItemStackRequestAction a&&a.getCount()>0)return slot(a.getSource(),currentNetId,allowMissingId);
        if(action instanceof SwapAction a){
            int source=slot(a.getSource(),currentNetId,allowMissingId);
            if(source>=0)return source;
            // Do not invoke a menu button by depositing a real held item into a slot.
            if(cursorEmpty&&a.getSource()!=null&&a.getSource().getContainer()==ContainerSlotType.CURSOR&&a.getSource().getStackNetworkId()<=0)
                return slot(a.getDestination(),currentNetId,allowMissingId);
        }
        // Touch/creative variants legitimately request drop/destroy from a chest; reject the mutation.
        if(action instanceof DropAction a&&a.getCount()>0)return slot(a.getSource(),currentNetId,allowMissingId);
        if(action instanceof DestroyAction a&&a.getCount()>0)return slot(a.getSource(),currentNetId,allowMissingId);
        return -1;
    }
}
