package ru.nexora.gameplay.trade;

import cn.nukkit.item.Item;
import java.util.*;
import static ru.nexora.gameplay.trade.TradeCatalog.Product;

/** Only the 36 ordinary inventory slots, never armor/offhand/cursor.
 * Planning is pure; any uncertain write is left for journal reconciliation.
 */
final class InventoryPlan {
    static final int SIZE=36, MAX_QUANTITY=SIZE*64;
    record Line(Product product,int quantity){}
    record Change(int slot,Item before,Item after){}
    enum Outcome{SUCCESS,NO_CHANGE,UNCERTAIN}
    interface Access {Item get(int slot);boolean set(int slot,Item item);}
    private final List<Change> changes;
    private InventoryPlan(List<Change> changes){this.changes=List.copyOf(changes);}
    static Item copy(Item i){return i==null||i.isNull()?Item.AIR_ITEM.clone():i.clone();}
    static Item[] snapshot(Access access){
        Item[] items=new Item[SIZE];for(int i=0;i<SIZE;i++)items[i]=copy(access.get(i));return items;
    }
    static boolean same(Item a,Item b){
        boolean empty=a==null||a.isNull(),emptyB=b==null||b.isNull();
        return empty||emptyB?empty==emptyB:a.equalsExact(b);
    }
    private static boolean legit(Item i){return i!=null&&!i.isNull()&&i.getCount()>0&&i.getCount()<=Math.min(64,i.getMaxStackSize());}
    static int count(Item[] inventory,Product p){
        int qty=0;for(Item item:inventory)if(legit(item)&&p.matches(item))qty+=item.getCount();return qty;
    }
    static List<Line> all(Item[] inventory,Collection<Product> products){
        List<Line> result=new ArrayList<>();
        for(Product p:products)if(p.sell()>0){int qty=count(inventory,p);if(qty>0)result.add(new Line(p,qty));}
        return List.copyOf(result);
    }
    static InventoryPlan buy(Item[] before,Product p,int quantity){
        if(quantity<1||quantity>64||p.buy()<=0)return null;
        Item[] after=Arrays.stream(before).map(InventoryPlan::copy).toArray(Item[]::new);
        int remain=quantity,max=Math.min(64,p.template().getMaxStackSize());
        for(int i=0;i<SIZE&&remain>0;i++){
            Item item=after[i];
            if(!legit(item)||!p.matches(item)||item.getCount()>=max)continue;
            int amount=Math.min(remain,max-item.getCount());item.setCount(item.getCount()+amount);remain-=amount;
        }
        for(int i=0;i<SIZE&&remain>0;i++)if(after[i].isNull()){
            int amount=Math.min(remain,max);after[i]=p.item(amount);remain-=amount;
        }
        return remain==0?diff(before,after):null;
    }
    static InventoryPlan sell(Item[] before,List<Line> lines){
        if(lines.isEmpty()||lines.stream().mapToInt(Line::quantity).sum()>MAX_QUANTITY)return null;
        Item[] after=Arrays.stream(before).map(InventoryPlan::copy).toArray(Item[]::new);
        for(Line line:lines){
            Product p=line.product;if(line.quantity<=0||p.sell()<=0)return null;int remain=line.quantity;
            for(int i=0;i<SIZE&&remain>0;i++){
                Item item=after[i];if(!legit(item)||!p.matches(item))continue;
                int take=Math.min(remain,item.getCount());int next=item.getCount()-take;remain-=take;
                after[i]=next==0?Item.AIR_ITEM.clone():p.item(next);
            }
            if(remain!=0)return null;
        }
        return diff(before,after);
    }
    private static InventoryPlan diff(Item[] before,Item[] after){
        List<Change> result=new ArrayList<>();
        for(int i=0;i<SIZE;i++)if(!same(before[i],after[i]))result.add(new Change(i,copy(before[i]),copy(after[i])));
        return new InventoryPlan(result);
    }
    Outcome apply(Access access){
        // Recheck every affected slot before the very first write.
        for(Change c:changes)if(!same(access.get(c.slot),c.before))return Outcome.NO_CHANGE;
        try{
            for(Change c:changes){
                if(!same(access.get(c.slot),c.before)||!access.set(c.slot,copy(c.after))||!same(access.get(c.slot),c.after))return Outcome.UNCERTAIN;
            }
            // Inventory listeners can mutate previously written slots. Verify final result.
            for(Change c:changes)if(!same(access.get(c.slot),c.after))return Outcome.UNCERTAIN;
            return Outcome.SUCCESS;
        }catch(RuntimeException e){return Outcome.UNCERTAIN;}
    }
    int slots(){return changes.size();}
}
