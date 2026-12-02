package huaning.stone;

import java.util.List;

final class PlaceIcons {
    static final List<String> ALL=List.of("✦","⌂","⚒","⚓","❀","⚑");
    static String icon(String name){for(String i:ALL)if(name.startsWith(i+" "))return i;return "✦";}
    static String plain(String name){String prefix=icon(name)+" ";return name.startsWith(prefix)?name.substring(prefix.length()):name;}
}
