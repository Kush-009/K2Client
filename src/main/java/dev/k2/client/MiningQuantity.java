package dev.k2.client;
import java.util.Locale;
import java.util.regex.Pattern;
record MiningQuantity(String target,int amount,Unit unit){
    enum Unit{ITEM,STACK,SHULKER}
    static MiningQuantity unlimited(String target){return new MiningQuantity(target,0,Unit.ITEM);}
    static MiningQuantity parse(String raw){
        String input=raw.strip();
        var m=Pattern.compile("^(.+?)\\s+(\\d+)(?:\\s+(items?|stacks?|shulkers?))?$",Pattern.CASE_INSENSITIVE).matcher(input);
        if(!m.matches()){
            if(input.isEmpty()||input.matches(".*\\s+\\d+\\s+.*"))throw new IllegalArgumentException("Use #mine <block> [quantity] [item|stack|shulker]");
            return unlimited(input);
        }
        int count;
        try{count=Integer.parseInt(m.group(2));}catch(NumberFormatException e){throw new IllegalArgumentException("Quantity too large.");}
        if(count<1)throw new IllegalArgumentException("Quantity must be positive.");
        String u=m.group(3)==null?"item":m.group(3).toLowerCase(Locale.ROOT).replaceFirst("s$","");
        return new MiningQuantity(m.group(1),count,Unit.valueOf(u.toUpperCase(Locale.ROOT)));
    }
    int items(int stackSize){
        if(amount==0)return 0;
        long factor=switch(unit){case ITEM->1;case STACK->Math.max(1,stackSize);case SHULKER->27L*Math.max(1,stackSize);};
        long total=amount*factor;
        if(total>Integer.MAX_VALUE)throw new IllegalArgumentException("Quantity too large.");
        return (int)total;
    }
}
