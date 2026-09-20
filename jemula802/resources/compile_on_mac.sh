

javac -g:none \
  -classpath ".:jemula802/bin:jemula/bin:jemula/lib/xstream-1.3.1.jar:jemula/lib/jfreechart-1.5.3.jar:jemula/lib/jcommon-1.0.23.jar" \
  -d jemula/bin \
  jemula/src/plot/*.java jemula/src/kernel/*.java jemula/src/statistics/*.java


javac -g:none \
  -classpath ".:jemula802/bin:jemula/bin:jemula/lib/xstream-1.3.1.jar:jemula/lib/jfreechart-1.5.3.jar:jemula/lib/jcommon-1.0.23.jar:jemula/lib/commons-io-2.14.0.jar" \
  -d jemula802/bin \
  jemula802/src/emulator/*.java \
  jemula802/src/layer0_medium/*.java \
  jemula802/src/layer1_802Phy/*.java \
  jemula802/src/layer1_80211Phy/*.java \
  jemula802/src/layer2_802Mac/*.java \
  jemula802/src/layer2_80211Mac/*.java \
  jemula802/src/layer2_802Algorithms/*.java \
  jemula802/src/layer3_network/*.java \
  jemula802/src/layer5_application/*.java \
  jemula802/src/layer4_transport/*.java \
  jemula802/src/station/*.java \
  jemula802/src/visualization/*.java \
  jemula802/src/util/*.java \
  jemula802/src/gui/*.java
