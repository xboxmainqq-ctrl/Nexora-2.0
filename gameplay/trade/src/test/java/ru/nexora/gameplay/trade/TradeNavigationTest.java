package ru.nexora.gameplay.trade;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static ru.nexora.gameplay.trade.TradeCatalog.Category;

class TradeNavigationTest {
    private static final Set<String> PRODUCTS=Set.of("redstone","diamond","bread");
    @Test void categoryDirectCommandsAndRussianAliasesAreTextRoutes(){
        var blocks=TradeNavigation.direct(new String[]{"blocks"},PRODUCTS);
        assertEquals(new TradeNavigation.Route(Category.BLOCKS,0,true),blocks);
        assertEquals(new TradeNavigation.Route(Category.BLOCKS,1,true),TradeNavigation.direct(new String[]{"блоки","2"},PRODUCTS));
        assertEquals(new TradeNavigation.Route(Category.BREW,2,true),TradeNavigation.direct(new String[]{"ЗЕЛЬЯ","page","3"},PRODUCTS));
        assertFalse(TradeNavigation.direct(new String[]{"blocks","zero"},PRODUCTS).valid());
    }
    @Test void ambiguousCategoryDoesNotReinterpretOriginalProductQuote(){
        assertEquals(new TradeNavigation.Route(Category.REDSTONE,0,true),TradeNavigation.direct(new String[]{"redstone"},PRODUCTS));
        assertNull(TradeNavigation.direct(new String[]{"redstone","16"},PRODUCTS));
        assertNull(TradeNavigation.direct(new String[]{"redstone","16","confirm"},PRODUCTS));
        assertEquals(new TradeNavigation.Route(Category.REDSTONE,1,true),TradeNavigation.direct(new String[]{"redstone","page","2"},PRODUCTS));
        assertNull(TradeNavigation.direct(new String[]{"diamond","16"},PRODUCTS));
    }
    @Test void pageRememberedIndependentlyForBuyerShopAndDifferentPlayers(){
        UUID first=UUID.randomUUID(),other=UUID.randomUUID();TradeNavigation nav=new TradeNavigation();
        var buy=nav.remember(first,true,Category.BLOCKS,0,34);
        assertEquals(1,nav.adjacent(buy,1,34));
        var sell=nav.remember(first,false,Category.FARM,0,18);
        assertEquals(1,nav.adjacent(sell,1,18));
        assertEquals(Category.BLOCKS,nav.current(first,true).category());
        assertEquals(Category.FARM,nav.current(first,false).category());
        assertNull(nav.current(other,true));
        nav.clear(first);assertNull(nav.current(first,true));assertNull(nav.current(first,false));
    }
    @Test void nextPrevAndExplicitPagesClampToExistingItems(){
        TradeNavigation nav=new TradeNavigation();UUID id=UUID.randomUUID();
        var first=nav.remember(id,true,Category.BLOCKS,0,34);
        assertEquals(0,nav.adjacent(first,-1,34));
        var last=nav.remember(id,true,Category.BLOCKS,500,34);
        assertEquals(2,last.page());assertEquals(2,nav.adjacent(last,1,34));assertEquals(1,nav.adjacent(last,-1,34));
        nav.rememberGui(id,true,Category.BLOCKS,1,34);assertEquals(1,nav.current(id,true).page());
        assertEquals(0,TradeNavigation.clamp(99,0,TradeNavigation.TEXT_PAGE));
        assertNull(TradeNavigation.page("0"));assertNull(TradeNavigation.page("2147483648"));
    }
}
