

javac -g:none \
  -classpath ".:simulator/engine/bin:simulator/kernel/bin:simulator/kernel/lib/xstream-1.3.1.jar" \
  -d simulator/kernel/bin \
  simulator/kernel/src/plot/*.java simulator/kernel/src/kernel/*.java simulator/kernel/src/statistics/*.java


javac -g:none \
  -classpath ".:simulator/engine/bin:simulator/kernel/bin:simulator/kernel/lib/xstream-1.3.1.jar:simulator/kernel/lib/commons-io-2.14.0.jar" \
  -d simulator/engine/bin \
  simulator/engine/src/emulator/*.java \
  simulator/engine/src/layer0_medium/*.java \
  simulator/engine/src/layer1_802Phy/*.java \
  simulator/engine/src/layer1_80211Phy/*.java \
  simulator/engine/src/layer2_802Mac/*.java \
  simulator/engine/src/layer2_80211Mac/*.java \
  my-simulations/algorithms/layer2_802Algorithms/*.java \
  simulator/engine/src/layer3_network/*.java \
  simulator/engine/src/layer5_application/*.java \
  simulator/engine/src/layer4_transport/*.java \
  simulator/engine/src/station/*.java \
  simulator/engine/src/visualization/*.java \
  simulator/engine/src/util/*.java \
  simulator/engine/src/gui/*.java
