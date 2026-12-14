package dev.k2.client;
class SearchRulesTest {
 public static void main(String[] args) {
  assert SearchRules.normalize("quatz").equals("minecraft:nether_quartz_ore");
  assert SearchRules.normalize("Crafter").equals("minecraft:crafter");
  assert SearchRules.rtp("minecraft:nether_quartz_ore").equals("rtp nether");
  assert SearchRules.rtp("minecraft:end_stone").equals("rtp end");
  assert SearchRules.rtp("minecraft:hopper").equals("rtp");
  System.out.println("5 assertions passed");
 }
}
