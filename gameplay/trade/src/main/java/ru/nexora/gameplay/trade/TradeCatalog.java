package ru.nexora.gameplay.trade;

import cn.nukkit.item.Item;
import cn.nukkit.utils.Config;
import java.util.*;

final class TradeCatalog {
    enum Category {
        BLOCKS("Блоки и стройка",4),WOOD("Дерево",17),DECOR("Декор",20),ORES("Руды и ценности",264),
        FARM("Фермер",296),FOOD("Еда и рыбалка",297),MOBS("Добыча с мобов",352),
        REDSTONE("Механизмы",331),NETHER("Ад и Край",49),TOOLS("Инструменты",257),
        ARMOR("Броня и оружие",307),BREW("Зельеварение",379),UTILITY("Разное",54);
        final String title;final int icon;
        Category(String title,int icon){this.title=title;this.icon=icon;}
        static Category parse(String s,Category fallback){try{return valueOf(s.toUpperCase(Locale.ROOT));}catch(Exception e){return fallback;}}
    }
    record Definition(String key,Category category,String selector,String name,int buy,int sell){}
    record Product(String key,Category category,Item template,String name,int buy,int sell,boolean configured){
        Item item(int count){Item copy=template.clone();copy.setCount(count);return copy;}
        boolean matches(Item other){return other!=null&&!other.isNull()&&!other.hasCompoundTag()&&template.equals(other,true,true);}
        boolean supports(int protocol){try{return template.isSupportedOn(protocol);}catch(RuntimeException e){return false;}}
        boolean available(boolean buying){return (buying?buy:sell)>0;}
        Product prices(int newBuy,int newSell){return new Product(key,category,template,name,newBuy,newSell,configured);}
    }
    // Existing 0.6 defaults retain their exact prices and command keys. Fresh installs use
    // the same 11 base products from config; additions are in-code fallbacks, not config edits.
    static final List<Definition> BASE=List.of(
        new Definition("cobble",Category.BLOCKS,"i:4","Булыжник",3,1),new Definition("logs",Category.WOOD,"i:17","Дубовые брёвна",8,3),
        new Definition("wheat",Category.FARM,"i:296","Пшеница",6,2),new Definition("carrot",Category.FARM,"i:391","Морковь",6,2),
        new Definition("potato",Category.FARM,"i:392","Картофель",6,2),new Definition("beetroot",Category.FARM,"i:457","Свёкла",8,3),
        new Definition("iron",Category.ORES,"i:265","Железо",28,12),new Definition("gold",Category.ORES,"i:266","Золото",38,16),
        new Definition("diamond",Category.ORES,"i:264","Алмаз",140,60),new Definition("bread",Category.FOOD,"i:297","Хлеб",14,4),
        new Definition("pearls",Category.NETHER,"i:368","Жемчуг Края",60,20)
    );
    static final List<Definition> EXPANDED;
    static {
        List<Definition> d=new ArrayList<>();
        add(d,Category.BLOCKS,"""
            stone|i:1|Камень|4|1
            sand|i:12|Песок|4|1
            gravel|i:13|Гравий|4|1
            glass|i:20|Стекло|7|2
            clay|i:337|Глина|9|2
            dirt|minecraft:dirt|Земля|3|1
            grass_block|minecraft:grass_block|Дёрн|12|0
            coarse_dirt|minecraft:coarse_dirt|Каменистая земля|6|0
            granite|minecraft:granite|Гранит|5|1
            diorite|minecraft:diorite|Диорит|5|1
            andesite|minecraft:andesite|Андезит|5|1
            deepslate|minecraft:deepslate|Глубинный сланец|5|1
            cobbled_deepslate|minecraft:cobbled_deepslate|Колотый сланец|5|1
            tuff|minecraft:tuff|Туф|6|1
            calcite|minecraft:calcite|Кальцит|9|2
            sandstone|minecraft:sandstone|Песчаник|17|0
            red_sand|minecraft:red_sand|Красный песок|7|1
            red_sandstone|minecraft:red_sandstone|Красный песчаник|28|0
            stone_bricks|minecraft:stone_bricks|Каменные кирпичи|7|0
            mossy_stone_bricks|minecraft:mossy_stone_bricks|Замшелые кирпичи|10|0
            polished_granite|minecraft:polished_granite|Полированный гранит|7|0
            polished_diorite|minecraft:polished_diorite|Полированный диорит|7|0
            polished_andesite|minecraft:polished_andesite|Полированный андезит|7|0
            deepslate_bricks|minecraft:deepslate_bricks|Кирпичи из сланца|10|0
            deepslate_tiles|minecraft:deepslate_tiles|Плитка из сланца|11|0
            bricks|minecraft:brick_block|Кирпичный блок|30|0
            clay_block|minecraft:clay|Глиняный блок|48|0
            terracotta|minecraft:hardened_clay|Терракота|35|0
            obsidian|i:49|Обсидиан|55|18
            basalt|minecraft:basalt|Базальт|10|2
            blackstone|minecraft:blackstone|Чернит|10|2
            polished_blackstone|minecraft:polished_blackstone|Полированный чернит|13|0
            tuff_stairs|minecraft:polished_tuff_stairs|Ступени из туфа|15|0
            """);
        add(d,Category.WOOD,"""
            oak_planks|minecraft:oak_planks|Дубовые доски|3|1
            spruce_log|minecraft:spruce_log|Еловые брёвна|9|3
            birch_log|minecraft:birch_log|Берёзовые брёвна|9|3
            jungle_log|minecraft:jungle_log|Тропические брёвна|11|3
            acacia_log|minecraft:acacia_log|Акациевые брёвна|10|3
            dark_oak_log|minecraft:dark_oak_log|Тёмные дубовые брёвна|11|3
            mangrove_log|minecraft:mangrove_log|Мангровые брёвна|14|4
            cherry_log|minecraft:cherry_log|Вишнёвые брёвна|14|4
            spruce_planks|minecraft:spruce_planks|Еловые доски|3|1
            birch_planks|minecraft:birch_planks|Берёзовые доски|3|1
            jungle_planks|minecraft:jungle_planks|Тропические доски|4|1
            acacia_planks|minecraft:acacia_planks|Акациевые доски|4|1
            dark_oak_planks|minecraft:dark_oak_planks|Тёмные дубовые доски|4|1
            mangrove_planks|minecraft:mangrove_planks|Мангровые доски|5|1
            cherry_planks|minecraft:cherry_planks|Вишнёвые доски|5|1
            stick|minecraft:stick|Палка|3|0
            oak_sapling|minecraft:oak_sapling|Саженец дуба|12|1
            spruce_sapling|minecraft:spruce_sapling|Саженец ели|13|1
            birch_sapling|minecraft:birch_sapling|Саженец берёзы|13|1
            jungle_sapling|minecraft:jungle_sapling|Тропический саженец|15|1
            acacia_sapling|minecraft:acacia_sapling|Саженец акации|15|1
            dark_oak_sapling|minecraft:dark_oak_sapling|Саженец тёмного дуба|16|1
            cherry_sapling|minecraft:cherry_sapling|Саженец вишни|20|2
            ladder|minecraft:ladder|Лестница|8|0
            oak_fence|minecraft:oak_fence|Дубовый забор|7|0
            oak_door|minecraft:wooden_door|Дубовая дверь|12|0
            oak_trapdoor|minecraft:trapdoor|Дубовый люк|12|0
            """);
        add(d,Category.DECOR,"""
            white_wool|minecraft:white_wool|Белая шерсть|14|2
            black_wool|minecraft:black_wool|Чёрная шерсть|16|2
            red_wool|minecraft:red_wool|Красная шерсть|16|2
            blue_wool|minecraft:blue_wool|Синяя шерсть|16|2
            purple_wool|minecraft:purple_wool|Фиолетовая шерсть|16|2
            white_concrete|minecraft:white_concrete|Белый бетон|18|0
            black_concrete|minecraft:black_concrete|Чёрный бетон|18|0
            red_concrete|minecraft:red_concrete|Красный бетон|18|0
            purple_concrete|minecraft:purple_concrete|Фиолетовый бетон|18|0
            blue_concrete|minecraft:blue_concrete|Синий бетон|18|0
            clear_glass_pane|minecraft:glass_pane|Стеклянная панель|4|0
            purple_stained_glass|minecraft:purple_stained_glass|Фиолетовое стекло|12|0
            black_stained_glass|minecraft:black_stained_glass|Чёрное стекло|12|0
            sea_lantern|minecraft:sea_lantern|Морской фонарь|65|0
            lantern|minecraft:lantern|Фонарь|28|0
            soul_lantern|minecraft:soul_lantern|Фонарь душ|35|0
            torch|minecraft:torch|Факел|6|0
            glowstone|minecraft:glowstone|Светокамень|40|0
            bookshelf|minecraft:bookshelf|Книжная полка|60|0
            flower_pot|minecraft:flower_pot|Цветочный горшок|30|0
            painting|minecraft:painting|Картина|26|0
            item_frame|minecraft:frame|Рамка|35|0
            white_dye|minecraft:white_dye|Белый краситель|10|0
            black_dye|minecraft:black_dye|Чёрный краситель|12|0
            red_dye|minecraft:red_dye|Красный краситель|10|0
            purple_dye|minecraft:purple_dye|Фиолетовый краситель|16|0
            blue_dye|minecraft:blue_dye|Синий краситель|10|0
            """);
        add(d,Category.ORES,"""
            coal|i:263|Уголь|16|5
            emerald|i:388|Изумруд|90|30
            quartz|i:406|Кварц|14|4
            lapis|minecraft:lapis_lazuli|Лазурит|15|4
            copper|minecraft:copper_ingot|Медный слиток|17|5
            raw_iron|minecraft:raw_iron|Сырое железо|0|8
            raw_gold|minecraft:raw_gold|Сырое золото|0|11
            raw_copper|minecraft:raw_copper|Сырая медь|0|3
            amethyst|minecraft:amethyst_shard|Осколок аметиста|22|6
            iron_nugget|minecraft:iron_nugget|Кусочек железа|5|1
            gold_nugget|minecraft:gold_nugget|Кусочек золота|6|1
            coal_block|minecraft:coal_block|Угольный блок|155|0
            iron_block|minecraft:iron_block|Железный блок|260|0
            gold_block|minecraft:gold_block|Золотой блок|350|0
            diamond_block|minecraft:diamond_block|Алмазный блок|1300|0
            emerald_block|minecraft:emerald_block|Изумрудный блок|850|0
            lapis_block|minecraft:lapis_block|Лазуритовый блок|145|0
            copper_block|minecraft:copper_block|Медный блок|165|0
            flint|minecraft:flint|Кремень|9|2
            charcoal|minecraft:charcoal|Древесный уголь|12|2
            """);
        add(d,Category.FARM,"""
            sugarcane|i:338|Тростник|6|1
            melon|i:360|Ломтик арбуза|4|1
            pumpkin|i:86|Тыква|14|4
            melon_block|minecraft:melon_block|Арбуз|40|0
            cactus|minecraft:cactus|Кактус|7|1
            bamboo|minecraft:bamboo|Бамбук|6|1
            kelp|minecraft:kelp|Ламинария|6|1
            dried_kelp|minecraft:dried_kelp|Сушёная ламинария|8|1
            sweet_berries|minecraft:sweet_berries|Сладкие ягоды|6|1
            glow_berries|minecraft:glow_berries|Светящиеся ягоды|8|2
            cocoa|minecraft:cocoa_beans|Какао-бобы|9|2
            brown_mushroom|minecraft:brown_mushroom|Коричневый гриб|9|2
            red_mushroom|minecraft:red_mushroom|Красный гриб|9|2
            wheat_seeds|minecraft:wheat_seeds|Семена пшеницы|4|1
            melon_seeds|minecraft:melon_seeds|Семена арбуза|5|0
            pumpkin_seeds|minecraft:pumpkin_seeds|Семена тыквы|6|0
            beetroot_seeds|minecraft:beetroot_seeds|Семена свёклы|5|0
            hay_bale|minecraft:hay_block|Сноп сена|58|0
            bone_meal|minecraft:bone_meal|Костная мука|6|0
            sugar|minecraft:sugar|Сахар|8|1
            """);
        add(d,Category.FOOD,"""
            steak|i:364|Стейк|20|5
            apple|minecraft:apple|Яблоко|10|2
            beef|minecraft:beef|Сырая говядина|12|3
            porkchop|minecraft:porkchop|Сырая свинина|10|3
            cooked_porkchop|minecraft:cooked_porkchop|Жареная свинина|18|4
            chicken|minecraft:chicken|Сырая курица|9|2
            cooked_chicken|minecraft:cooked_chicken|Жареная курица|16|3
            mutton|minecraft:mutton|Сырая баранина|12|3
            cooked_mutton|minecraft:cooked_mutton|Жареная баранина|20|4
            rabbit|minecraft:rabbit|Сырая крольчатина|12|3
            cooked_rabbit|minecraft:cooked_rabbit|Жареная крольчатина|21|4
            cod|minecraft:cod|Треска|12|3
            cooked_cod|minecraft:cooked_cod|Жареная треска|20|4
            salmon|minecraft:salmon|Лосось|15|4
            cooked_salmon|minecraft:cooked_salmon|Жареный лосось|24|5
            tropical_fish|minecraft:tropical_fish|Тропическая рыба|0|6
            pufferfish|minecraft:pufferfish|Иглобрюх|22|5
            baked_potato|minecraft:baked_potato|Печёный картофель|10|1
            pumpkin_pie|minecraft:pumpkin_pie|Тыквенный пирог|35|0
            cookie|minecraft:cookie|Печенье|5|0
            golden_carrot|minecraft:golden_carrot|Золотая морковь|72|0
            golden_apple|minecraft:golden_apple|Золотое яблоко|360|0
            cake|minecraft:cake|Торт|85|0
            """);
        add(d,Category.MOBS,"""
            string|i:287|Нить|8|2
            bone|i:352|Кость|8|2
            gunpowder|i:289|Порох|18|6
            leather|i:334|Кожа|18|5
            slimeball|i:341|Сгусток слизи|22|7
            rotten_flesh|minecraft:rotten_flesh|Гнилая плоть|6|1
            feather|minecraft:feather|Перо|9|2
            egg|minecraft:egg|Яйцо|8|1
            rabbit_hide|minecraft:rabbit_hide|Кроличья шкурка|14|3
            rabbit_foot|minecraft:rabbit_foot|Кроличья лапка|35|8
            ink_sac|minecraft:ink_sac|Чернильный мешок|13|3
            glow_ink_sac|minecraft:glow_ink_sac|Светящийся мешок|20|5
            prismarine_shard|minecraft:prismarine_shard|Осколок призмарина|0|5
            prismarine_crystals|minecraft:prismarine_crystals|Кристаллы призмарина|0|8
            phantom_membrane|minecraft:phantom_membrane|Мембрана фантома|48|13
            shulker_shell|minecraft:shulker_shell|Панцирь шалкера|0|35
            """);
        add(d,Category.REDSTONE,"""
            redstone|i:331|Редстоун|10|3
            redstone_block|minecraft:redstone_block|Редстоуновый блок|100|0
            lever|minecraft:lever|Рычаг|8|0
            redstone_torch|minecraft:redstone_torch|Редстоуновый факел|17|0
            repeater|minecraft:repeater|Повторитель|55|0
            comparator|minecraft:comparator|Компаратор|62|0
            piston|minecraft:piston|Поршень|80|0
            sticky_piston|minecraft:sticky_piston|Липкий поршень|115|0
            observer|minecraft:observer|Наблюдатель|65|0
            dispenser|minecraft:dispenser|Раздатчик|76|0
            dropper|minecraft:dropper|Выбрасыватель|50|0
            hopper|minecraft:hopper|Воронка|180|0
            rail|minecraft:rail|Рельсы|12|0
            powered_rail|minecraft:golden_rail|Энергорельсы|50|0
            activator_rail|minecraft:activator_rail|Активирующие рельсы|45|0
            detector_rail|minecraft:detector_rail|Нажимные рельсы|45|0
            minecart|minecraft:minecart|Вагонетка|155|0
            tnt|minecraft:tnt|Динамит|160|0
            target|minecraft:target|Мишень|24|0
            note_block|minecraft:noteblock|Нотный блок|45|0
            daylight_detector|minecraft:daylight_detector|Датчик света|80|0
            slime_block|minecraft:slime|Блок слизи|210|0
            """);
        add(d,Category.NETHER,"""
            netherrack|minecraft:netherrack|Незерак|5|1
            soul_sand|minecraft:soul_sand|Песок душ|8|1
            soul_soil|minecraft:soul_soil|Почва душ|8|1
            crimson_stem|minecraft:crimson_stem|Багровый стебель|15|3
            warped_stem|minecraft:warped_stem|Искажённый стебель|15|3
            crimson_planks|minecraft:crimson_planks|Багровые доски|5|1
            warped_planks|minecraft:warped_planks|Искажённые доски|5|1
            nether_bricks|minecraft:nether_brick|Адский кирпичный блок|15|0
            nether_wart|minecraft:nether_wart|Адский нарост|12|2
            crying_obsidian|minecraft:crying_obsidian|Плачущий обсидиан|80|0
            magma_block|minecraft:magma|Магмовый блок|35|0
            end_stone|minecraft:end_stone|Камень Края|12|2
            end_bricks|minecraft:end_bricks|Кирпичи Края|18|0
            chorus_fruit|minecraft:chorus_fruit|Плод хоруса|18|4
            popped_chorus|minecraft:popped_chorus_fruit|Приготовленный хорус|26|0
            ender_eye|minecraft:ender_eye|Око Края|100|0
            purpur|minecraft:purpur_block|Пурпурный блок|24|0
            netherite_scrap|minecraft:netherite_scrap|Незеритовый лом|0|100
            """);
        add(d,Category.TOOLS,"""
            stone_pickaxe|minecraft:stone_pickaxe|Каменная кирка|24|0
            stone_axe|minecraft:stone_axe|Каменный топор|24|0
            stone_shovel|minecraft:stone_shovel|Каменная лопата|15|0
            stone_hoe|minecraft:stone_hoe|Каменная мотыга|20|0
            iron_pickaxe|minecraft:iron_pickaxe|Железная кирка|105|0
            iron_axe|minecraft:iron_axe|Железный топор|105|0
            iron_shovel|minecraft:iron_shovel|Железная лопата|48|0
            iron_hoe|minecraft:iron_hoe|Железная мотыга|77|0
            diamond_pickaxe|minecraft:diamond_pickaxe|Алмазная кирка|470|0
            diamond_axe|minecraft:diamond_axe|Алмазный топор|470|0
            diamond_shovel|minecraft:diamond_shovel|Алмазная лопата|175|0
            diamond_hoe|minecraft:diamond_hoe|Алмазная мотыга|330|0
            fishing_rod|minecraft:fishing_rod|Удочка|45|0
            shears|minecraft:shears|Ножницы|70|0
            flint_steel|minecraft:flint_and_steel|Огниво|45|0
            brush|minecraft:brush|Кисть|55|0
            """);
        add(d,Category.ARMOR,"""
            leather_helmet|minecraft:leather_helmet|Кожаный шлем|105|0
            leather_chestplate|minecraft:leather_chestplate|Кожаная куртка|165|0
            leather_leggings|minecraft:leather_leggings|Кожаные штаны|145|0
            leather_boots|minecraft:leather_boots|Кожаные ботинки|85|0
            iron_helmet|minecraft:iron_helmet|Железный шлем|170|0
            iron_chestplate|minecraft:iron_chestplate|Железный нагрудник|255|0
            iron_leggings|minecraft:iron_leggings|Железные поножи|225|0
            iron_boots|minecraft:iron_boots|Железные ботинки|140|0
            diamond_helmet|minecraft:diamond_helmet|Алмазный шлем|790|0
            diamond_chestplate|minecraft:diamond_chestplate|Алмазный нагрудник|1250|0
            diamond_leggings|minecraft:diamond_leggings|Алмазные поножи|1100|0
            diamond_boots|minecraft:diamond_boots|Алмазные ботинки|640|0
            stone_sword|minecraft:stone_sword|Каменный меч|20|0
            iron_sword|minecraft:iron_sword|Железный меч|75|0
            diamond_sword|minecraft:diamond_sword|Алмазный меч|320|0
            shield|minecraft:shield|Щит|90|0
            bow|minecraft:bow|Лук|52|0
            crossbow|minecraft:crossbow|Арбалет|115|0
            arrow|i:262|Стрела|7|1
            """);
        add(d,Category.BREW,"""
            glass_bottle|minecraft:glass_bottle|Пузырёк|8|0
            spider_eye|minecraft:spider_eye|Глаз паука|12|3
            fermented_eye|minecraft:fermented_spider_eye|Маринованный глаз паука|32|0
            blaze_rod|minecraft:blaze_rod|Огненный стержень|42|11
            blaze_powder|minecraft:blaze_powder|Огненный порошок|25|3
            magma_cream|minecraft:magma_cream|Сгусток магмы|45|9
            glowstone_dust|minecraft:glowstone_dust|Светопыль|12|3
            ghast_tear|minecraft:ghast_tear|Слеза гаста|70|20
            glistering_melon|minecraft:glistering_melon_slice|Сверкающий арбуз|58|0
            brewing_stand|minecraft:brewing_stand|Зельеварка|78|0
            cauldron|minecraft:cauldron|Котёл|225|0
            """);
        add(d,Category.UTILITY,"""
            paper|i:339|Бумага|8|2
            snow|i:332|Снежок|3|1
            book|minecraft:book|Книга|40|0
            chest|minecraft:chest|Сундук|30|0
            crafting_table|minecraft:crafting_table|Верстак|16|0
            furnace|minecraft:furnace|Печь|30|0
            smoker|minecraft:smoker|Коптильня|75|0
            blast_furnace|minecraft:blast_furnace|Плавильная печь|175|0
            barrel|minecraft:barrel|Бочка|35|0
            ender_chest|minecraft:ender_chest|Эндер-сундук|600|0
            enchanting_table|minecraft:enchanting_table|Стол зачарований|550|0
            anvil|minecraft:anvil|Наковальня|950|0
            grindstone|minecraft:grindstone|Точило|50|0
            smithing_table|minecraft:smithing_table|Стол кузнеца|80|0
            stonecutter|minecraft:stonecutter_block|Камнерез|50|0
            compass|minecraft:compass|Компас|150|0
            clock|minecraft:clock|Часы|190|0
            bucket|minecraft:bucket|Ведро|100|0
            water_bucket|minecraft:water_bucket|Ведро воды|110|0
            lava_bucket|minecraft:lava_bucket|Ведро лавы|130|0
            snow_block|minecraft:snow|Снежный блок|15|0
            ice|minecraft:ice|Лёд|14|0
            packed_ice|minecraft:packed_ice|Плотный лёд|50|0
            """);
        EXPANDED=List.copyOf(d);
    }
    private static void add(List<Definition> result,Category category,String rows){
        for(String row:rows.strip().split("\\R")){
            String[] a=row.strip().split("\\|");if(a.length!=5)throw new IllegalArgumentException(row);
            result.add(new Definition(a[0],category,a[1],a[2],Integer.parseInt(a[3]),Integer.parseInt(a[4])));
        }
    }
    static Category defaultCategory(String key){
        return java.util.stream.Stream.concat(BASE.stream(),EXPANDED.stream()).filter(d->d.key.equals(key)).map(Definition::category).findFirst().orElse(Category.UTILITY);
    }
    static boolean safePrices(int buy,int sell){return buy>=0&&sell>=0&&(buy>0||sell>0)&&buy<=100000&&sell<=100000&&(buy==0||sell==0||buy>sell);}
    static Item resolve(String selector){
        Item item;
        if(selector.startsWith("i:")||selector.startsWith("b:")){
            String[] a=selector.split(":");
            int id=Integer.parseInt(a[1]),meta=a.length>2?Integer.parseInt(a[2]):0;
            item=selector.startsWith("b:")?Item.getBlockItem(id,meta,1):Item.get(id,meta,1);
            if(selector.startsWith("i:")&&item.getId()!=id)return null;
        }else{
            item=Item.fromString(selector);
            if(item==null||item.isNull()||!selector.equalsIgnoreCase(item.getNamespaceId()))return null;
        }
        if(item==null||item.isNull()||item.hasCompoundTag()||item.getCount()!=1||item.getMaxStackSize()<1||item.getMaxStackSize()>64)return null;
        try{if(!item.isSupportedOn(cn.nukkit.network.protocol.ProtocolInfo.CURRENT_PROTOCOL)||item.getNamespaceId().equals("minecraft:air"))return null;}catch(RuntimeException e){return null;}
        return item;
    }
    static String identity(Item item){return item.getNamespaceId()+"#"+item.getDamage();}
    static Map<String,Product> load(Config config,java.util.function.Consumer<String> warning){
        LinkedHashMap<String,Product> result=new LinkedHashMap<>();Set<String> ids=new HashSet<>();Set<String> configured=new HashSet<>();
        Set<String> disabled=new HashSet<>();config.getStringList("disabled-products").forEach(s->disabled.add(s.toLowerCase(Locale.ROOT)));
        for(String raw:config.getSection("items").getKeys(false)){
            String key=raw.toLowerCase(Locale.ROOT);configured.add(key);if(disabled.contains(key))continue;
            String path="items."+raw+".";
            int buy=config.getInt(path+"buy"),sell=config.getInt(path+"sell");
            String selector=config.getString(path+"identifier","");
            if(selector.isBlank())selector="i:"+config.getInt(path+"id")+":"+config.getInt(path+"meta",0);
            Category category=Category.parse(config.getString(path+"category",""),defaultCategory(key));
            install(result,ids,key,category,selector,config.getString(path+"name",key),buy,sell,true,warning);
        }
        if(config.getBoolean("expanded-catalog",true))for(Definition d:EXPANDED){
            if(configured.contains(d.key)||disabled.contains(d.key))continue;
            install(result,ids,d.key,d.category,d.selector,d.name,d.buy,d.sell,false,warning);
        }
        Map<String,String> aliases=new HashMap<>();
        Map<String,String> actualByIdentity=new HashMap<>();
        for(Product p:result.values())actualByIdentity.put(identity(p.template),p.key);
        for(Definition d:java.util.stream.Stream.concat(BASE.stream(),EXPANDED.stream()).toList()){
            if(result.containsKey(d.key))continue;
            try{Item item=resolve(d.selector);if(item!=null){String actual=actualByIdentity.get(identity(item));if(actual!=null)aliases.put(d.key,actual);}}
            catch(RuntimeException ignored){}
        }
        PriceGuard.protect(result,aliases,warning);
        return Collections.unmodifiableMap(result);
    }
    private static void install(Map<String,Product> result,Set<String> ids,String key,Category category,String selector,String name,int buy,int sell,boolean config,java.util.function.Consumer<String> warning){
        if(!key.matches("[a-z0-9_-]{1,48}")||!safePrices(buy,sell)){warning.accept("Unsafe product disabled: "+key);return;}
        try{
            Item item=resolve(selector);
            if(item==null){warning.accept("Unsupported item disabled: "+key+" ("+selector+")");return;}
            if(result.containsKey(key)||!ids.add(identity(item))){warning.accept("Duplicate item disabled: "+key);return;}
            result.put(key,new Product(key,category,item,name,buy,sell,config));
        }catch(RuntimeException|LinkageError e){warning.accept("Cannot load item "+key+" ("+selector+"): "+e);}
    }
}
