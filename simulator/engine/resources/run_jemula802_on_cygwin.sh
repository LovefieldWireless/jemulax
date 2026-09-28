# example:
#  ./simulator/engine/resources/run_Jemula802_on_cygwin.sh simulator/engine/scenarios/examples/Montana.xml

java -Xms2G -Xmx2G -classpath "./;simulator/engine/bin;simulator/kernel/bin;simulator/kernel/lib/xstream-1.3.1.jar" emulator.JE802Starter $1
