package ru.nexora.gameplay.trade;

import java.util.*;
import static ru.nexora.gameplay.trade.TradeCatalog.Product;

/**
 * Monotonic guard for predictable vanilla transformations/recipes. Keep legacy
 * configured prices unless an administrator has actually defined an exploitable
 * combination; in that case disable the payout rather than silently rewriting
 * their configuration. New defaults are clamped if a custom price makes them unsafe.
 */
final class PriceGuard {
    record Recipe(Map<String,Integer> inputs,String output,int quantity){}
    private static Recipe r(String input,int n,String output,int result){return new Recipe(Map.of(input,n),output,result);}
    private static Recipe r(Map<String,Integer> in,String out,int n){return new Recipe(in,out,n);}
    static List<Recipe> recipes(){
        List<Recipe> a=new ArrayList<>(List.of(
            r("cobble",1,"stone",1),r("stone",1,"cobble",1),r("sand",1,"glass",1),
            r("raw_iron",1,"iron",1),r("raw_gold",1,"gold",1),r("raw_copper",1,"copper",1),
            r("clay_block",1,"clay",4),r("clay",4,"clay_block",1),
            r("melon_block",1,"melon",9),r("melon",9,"melon_block",1),
            r("hay_bale",1,"wheat",9),r("wheat",9,"hay_bale",1),
            r("wheat",3,"bread",1),r("sugarcane",3,"paper",3),r("sugarcane",1,"sugar",1),
            r("logs",1,"charcoal",1),r("potato",1,"baked_potato",1),r("beef",1,"steak",1),
            r("porkchop",1,"cooked_porkchop",1),r("chicken",1,"cooked_chicken",1),r("mutton",1,"cooked_mutton",1),
            r("rabbit",1,"cooked_rabbit",1),r("cod",1,"cooked_cod",1),r("salmon",1,"cooked_salmon",1),r("kelp",1,"dried_kelp",1),
            r("blaze_rod",1,"blaze_powder",2),r("glowstone",1,"glowstone_dust",4),r("glowstone_dust",4,"glowstone",1),
            r("sea_lantern",1,"prismarine_crystals",5),r("snow_block",1,"snow",4),r("snow",4,"snow_block",1),
            r("ender_chest",1,"obsidian",8),r("string",4,"white_wool",1),r("bone",1,"bone_meal",3),
            r("slime_block",1,"slimeball",9),r("slimeball",9,"slime_block",1),
            r(Map.of("blaze_powder",1,"slimeball",1),"magma_cream",1),
            r(Map.of("pearls",1,"blaze_powder",1),"ender_eye",1),
            r(Map.of("flint",1,"stick",1,"feather",1),"arrow",4)
        ));
        for(String material:List.of("coal","iron","gold","diamond","emerald","lapis","copper","redstone")){
            a.add(r(material,9,material+"_block",1));a.add(r(material+"_block",1,material,9));
        }
        for(String metal:List.of("iron","gold")){a.add(r(metal,1,metal+"_nugget",9));a.add(r(metal+"_nugget",9,metal,1));}
        for(String wood:List.of("oak","spruce","birch","jungle","acacia","dark_oak","mangrove","cherry","crimson","warped")){
            String log=wood.equals("oak")?"logs":wood.equals("crimson")||wood.equals("warped")?wood+"_stem":wood+"_log";
            a.add(r(log,1,wood+"_planks",4));a.add(r(wood+"_planks",2,"stick",4));
        }
        return List.copyOf(a);
    }
    static void protect(Map<String,Product> products,Map<String,String> aliases,java.util.function.Consumer<String> warning){
        // Prices only become stricter, so enforcing one rule never reopens an earlier one.
        for(Recipe recipe:recipes()){
            Product out=products.get(aliases.getOrDefault(recipe.output,recipe.output));if(out==null||out.sell()<=0)continue;
            List<Product> sources=new ArrayList<>();long cost=0;
            for(var entry:recipe.inputs.entrySet()){
                Product in=products.get(aliases.getOrDefault(entry.getKey(),entry.getKey()));
                if(in==null||in.buy()==0){cost=-1;break;}
                sources.add(in);cost+=(long)in.buy()*entry.getValue();
            }
            if(cost<0||cost>(long)out.sell()*recipe.quantity)continue;
            if(out.configured()){
                // Preserve configured output payout by making a new input more expensive, if possible.
                Product adjustable=sources.stream().filter(p->!p.configured()).findFirst().orElse(null);
                if(adjustable!=null){
                    int qty=recipe.inputs.entrySet().stream().filter(e->aliases.getOrDefault(e.getKey(),e.getKey()).equals(adjustable.key())).mapToInt(Map.Entry::getValue).sum();long deficit=(long)out.sell()*recipe.quantity-cost+1;
                    long next=adjustable.buy()+(deficit+qty-1)/qty;
                    if(next<=100000){
                        products.put(adjustable.key(),adjustable.prices((int)next,adjustable.sell()));
                        warning.accept("Adjusted fallback buy price to prevent conversion arbitrage: "+adjustable.key());
                    }else{
                        products.put(adjustable.key(),adjustable.prices(0,adjustable.sell()));
                        warning.accept("Disabled fallback buy to prevent conversion arbitrage: "+adjustable.key());
                    }
                    continue;
                }
            }
            int next=out.configured()?0:(int)Math.max(0,(cost-1)/recipe.quantity);
            if(out.buy()>0)next=Math.min(next,out.buy()-1);
            products.put(out.key(),out.prices(out.buy(),next));
            warning.accept((out.configured()?"Configured unsafe conversion payout disabled (config preserved): ":"Reduced fallback payout to prevent conversion arbitrage: ")+out.key());
        }
        products.values().removeIf(p->p.buy()==0&&p.sell()==0);
    }
}
