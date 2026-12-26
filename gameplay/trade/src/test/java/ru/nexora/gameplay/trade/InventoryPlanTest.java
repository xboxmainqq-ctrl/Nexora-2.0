package ru.nexora.gameplay.trade;

import cn.nukkit.item.Item;
import cn.nukkit.nbt.tag.CompoundTag;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static ru.nexora.gameplay.trade.InventoryPlan.*;
import static ru.nexora.gameplay.trade.TradeCatalog.*;

class InventoryPlanTest {
    static class Fake implements Access{
        final Item[] a=new Item[SIZE];int writes;int failAt=-1;
        Fake(){Arrays.setAll(a,i->Item.AIR_ITEM.clone());}
        public Item get(int i){return a[i].clone();}
        public boolean set(int i,Item item){writes++;if(writes==failAt)return false;a[i]=item.clone();return true;}
    }
    static Product p(String key,int id,int meta,int buy,int sell){return new Product(key,Category.UTILITY,new Item(id,meta,1,key),key,buy,sell,true);}
    @Test void bulkSkipsNamedSignedEnchantedDamagedAndOversizedStacks(){
        Product diamond=p("diamond",264,0,140,60);
        Fake f=new Fake();f.a[0]=diamond.item(32);f.a[1]=diamond.item(20);
        f.a[2]=diamond.item(5);f.a[2].setCustomName("Donation");
        f.a[3]=diamond.item(2);f.a[3].setNamedTag(new CompoundTag().putString("nx_donor_signature","signed"));
        f.a[4]=diamond.item(3);f.a[4].setNamedTag(new CompoundTag().putString("ench","enchanted"));
        f.a[5]=diamond.item(9);f.a[5].setDamage(1);
        f.a[6]=diamond.item(65);
        List<Line> lines=all(snapshot(f),List.of(diamond));assertEquals(52,lines.getFirst().quantity());
        var plan=sell(snapshot(f),lines);assertNotNull(plan);assertEquals(2,plan.slots());assertEquals(Outcome.SUCCESS,plan.apply(f));
        assertTrue(f.a[0].isNull());assertTrue(f.a[1].isNull());for(int i=2;i<=6;i++)assertFalse(f.a[i].isNull());
        assertTrue(f.a[2].hasCustomName());assertTrue(f.a[3].hasCompoundTag());assertEquals(65,f.a[6].getCount());
    }
    @Test void buyUsesLegalStacksAndPrecheckCannotOverwriteChangedInventory(){
        Item tool=new Item(257,0,1,"Pickaxe"){@Override public int getMaxStackSize(){return 1;}};
        Product pick=new Product("pick",Category.TOOLS,tool,"Pickaxe",100,0,true);
        Fake f=new Fake();var plan=buy(snapshot(f),pick,4);assertNotNull(plan);assertEquals(4,plan.slots());
        f.a[2]=new Item(264,0,1,"diamond");assertEquals(Outcome.NO_CHANGE,plan.apply(f));assertEquals(0,f.writes);assertEquals(264,f.a[2].getId());
        var retry=buy(snapshot(f),pick,4);assertEquals(Outcome.SUCCESS,retry.apply(f));
        int picks=0;for(Item item:f.a)if(item.getId()==257){picks++;assertEquals(1,item.getCount());}
        assertEquals(4,picks);
    }
    @Test void partialInventoryWriteIsUncertainNotSuccess(){
        Product x=p("diamond",264,0,140,60);Fake f=new Fake();f.a[0]=x.item(64);f.a[1]=x.item(64);f.failAt=2;
        var plan=sell(snapshot(f),List.of(new Line(x,128)));assertNotNull(plan);assertEquals(Outcome.UNCERTAIN,plan.apply(f));
        assertTrue(f.a[0].isNull());assertEquals(64,f.a[1].getCount());
    }
    @Test void priceGuardPreventsConfiguredFallbackConversionWithoutChangingSafeLegacyPrices(){
        Map<String,Product> products=new LinkedHashMap<>();
        products.put("logs",p("logs",17,0,8,3));
        products.put("oak_planks",new Product("oak_planks",Category.WOOD,new Item(5,0,1),"Planks",3,3,false));
        products.put("iron",p("iron",265,0,28,12));
        products.put("iron_block",new Product("iron_block",Category.ORES,new Item(42,0,1),"Block",10,0,false));
        PriceGuard.protect(products,Map.of(),s->{});
        assertEquals(8,products.get("logs").buy());assertEquals(3,products.get("logs").sell());
        assertEquals(1,products.get("oak_planks").sell());
        assertTrue(products.get("iron_block").buy()>9*products.get("iron").sell());
        assertFalse(safePrices(10,10));assertFalse(safePrices(0,0));assertTrue(safePrices(0,10));
    }
}
