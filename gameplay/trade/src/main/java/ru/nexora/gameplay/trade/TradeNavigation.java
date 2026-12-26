package ru.nexora.gameplay.trade;

import java.util.*;
import static ru.nexora.gameplay.trade.TradeCatalog.Category;

/** Text navigation is independent from fake chest packet support. */
final class TradeNavigation {
    static final int TEXT_PAGE=16,GUI_PAGE=28;
    record Browse(Category category,int page){}
    record Key(UUID player,boolean buying){}
    record Route(Category category,int page,boolean valid){}
    private final Map<Key,Browse> current=new HashMap<>();
    private static final Map<String,Category> ALIASES=Map.ofEntries(
        Map.entry("строительство",Category.BLOCKS),Map.entry("стройка",Category.BLOCKS),Map.entry("блоки",Category.BLOCKS),
        Map.entry("дерево",Category.WOOD),Map.entry("древесина",Category.WOOD),
        Map.entry("декор",Category.DECOR),Map.entry("руды",Category.ORES),Map.entry("руда",Category.ORES),Map.entry("ресурсы",Category.ORES),
        Map.entry("ферма",Category.FARM),Map.entry("фермер",Category.FARM),Map.entry("урожай",Category.FARM),
        Map.entry("еда",Category.FOOD),Map.entry("рыба",Category.FOOD),Map.entry("мобы",Category.MOBS),Map.entry("трофеи",Category.MOBS),
        Map.entry("редстоун",Category.REDSTONE),Map.entry("механизмы",Category.REDSTONE),
        Map.entry("ад",Category.NETHER),Map.entry("край",Category.NETHER),Map.entry("инструменты",Category.TOOLS),
        Map.entry("оружие",Category.ARMOR),Map.entry("броня",Category.ARMOR),Map.entry("зелья",Category.BREW),Map.entry("зельеварение",Category.BREW),
        Map.entry("разное",Category.UTILITY)
    );
    static Category category(String value){
        if(value==null)return null;
        String s=value.strip().toLowerCase(Locale.ROOT);
        Category alias=ALIASES.get(s);
        return alias!=null?alias:Category.parse(s,null);
    }
    static String id(Category c){return c.name().toLowerCase(Locale.ROOT);}
    static Integer page(String value){
        if(value==null)return 0;
        try{int n=Integer.parseInt(value);return n<1?null:n-1;}
        catch(NumberFormatException e){return null;}
    }
    static int maxPage(int size,int perPage){return Math.max(0,(size-1)/perPage);}
    static int clamp(int requested,int size,int perPage){return Math.clamp(requested,0,maxPage(size,perPage));}

    /**
     * A direct category with a numeric argument may be a product order.
     * E.g. /shop redstone 16 remains the exact original quote syntax.
     * /shop redstone page 2 and /shop list redstone 2 are unambiguous browsing.
     */
    static Route direct(String[] args,Set<String> productKeys){
        if(args.length==0)return null;
        Category cat=category(args[0]);if(cat==null)return null;
        if(args.length==1)return new Route(cat,0,true);
        if(args.length==3&&args[1].equalsIgnoreCase("page")){
            Integer page=page(args[2]);return new Route(cat,page==null?0:page,page!=null);
        }
        if(args.length==2&&!productKeys.contains(args[0].toLowerCase(Locale.ROOT))){
            Integer page=page(args[1]);return new Route(cat,page==null?0:page,page!=null);
        }
        return null;
    }
    Browse remember(UUID player,boolean buying,Category category,int requested,int size){
        Browse result=new Browse(category,clamp(requested,size,TEXT_PAGE));current.put(new Key(player,buying),result);return result;
    }
    void rememberGui(UUID player,boolean buying,Category category,int requested,int size){
        int gui=clamp(requested,size,GUI_PAGE);
        remember(player,buying,category,gui*GUI_PAGE/TEXT_PAGE,size);
    }
    Browse current(UUID player,boolean buying){return current.get(new Key(player,buying));}
    int adjacent(Browse browse,int step,int size){
        return clamp(clamp(browse.page,size,TEXT_PAGE)+Integer.signum(step),size,TEXT_PAGE);
    }
    void clear(UUID uuid){current.remove(new Key(uuid,true));current.remove(new Key(uuid,false));}
    void clear(){current.clear();}
}
