package dev.k2.client;
class MiningQuantityTest {
 public static void main(String[] args){
  assert MiningQuantity.parse("sand 1").items(64)==1;
  assert MiningQuantity.parse("sand 1 stack").items(64)==64;
  assert MiningQuantity.parse("sand 1 shulker").items(64)==1728;
  assert MiningQuantity.parse("sand 2 shulkers").items(64)==3456;
  assert MiningQuantity.parse("hopper 1 stack").items(64)==64;
  assert MiningQuantity.parse("sand").items(64)==0;
  assert MiningQuantity.parse("red sand 2 stack").target().equals("red sand");
  try{MiningQuantity.parse("sand 0");throw new AssertionError();}catch(IllegalArgumentException expected){}
  System.out.println("Quantity tests passed");
 }
}
