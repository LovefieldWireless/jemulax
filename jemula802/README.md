This is Jemula802++
===================

> **Note:** this is no longer a repository of its own. It is one module of a
> single Gradle build, alongside `jemula`, and the root
> [`README.md`](../README.md) has the current setup and run instructions.
> There is nothing to clone separately any more: `jemula` sits beside this
> directory and the root `settings.gradle.kts` wires the two together. The
> Bitbucket links below point at the upstream project this came from. The
> rest of this file is the original description, kept as it was.

The emulation software to model 802.11 and other 802 wireless communication systems. This repository builds on the jemula emulation kernel. This project requires [Jemula++](https://bitbucket.org/lfield/jemula) as kernel.

Jemula802++ is published as is under a BSD free software license. It is primarily used for teaching and maintained by Lovefield Wireless.

  * [Lovefield Wireless GmbH](http://www.lovefield.ch)


Quick Start (Howto):
--------------------

[How to run a first emulation](https://bitbucket.org/lfield/jemula802/wiki/Home "User's Guide")

Overview:
---------

![jemula](https://bitbucket.org/lfield/jemula802/raw/8bc1b01040a1fcd2c245e467bd56e4782cc393c4/resources/Jemula802-example01.jpg)


Jemula 802 is a tool for simulating IEEE 802.11 wireless networks. It is also capable of simulating WIFI mesh networks as in the 802.11s draft. This page gives a general overview of the tool. If you are interested in using it, you can read the user guide.
Simulator

The tool is written in Java and has an event-based architecture. The connectivity model used is a unit disk model which means that whenever a station is inside a specified radius of another, the stations have a perfect, error free connection, outside this radius the stations are not connected. Simulations are configured using an XML file. In this XML file it is possible to specify values for almost every parameter in the system. The configuration parameters of the MAC layer are configurable separately for each station. 
The results of the simulation currently include throughput (end to end and per hop), offered throughput and delay (end to end and per hop).

Graphical User Interface:
----------

![jemula](https://bitbucket.org/lfield/jemula802/raw/8bc1b01040a1fcd2c245e467bd56e4782cc393c4/resources/Jemula802-example02.jpg)

Jemula provides a GUI to visualize packet traffic among stations. It displays the timeline of packet traffic for each station. Additionally it displays network allocation vectors and backoff times for each station. 

![jemula](https://bitbucket.org/lfield/jemula802/raw/8bc1b01040a1fcd2c245e467bd56e4782cc393c4/resources/gui04.jpg)


Animation:
---------

![jemula](https://bitbucket.org/lfield/jemula802/raw/8bc1b01040a1fcd2c245e467bd56e4782cc393c4/resources/Jemula802-example03.jpg)

Another type of visualization is the Google Earth animation of a scenario. In contrast to the packet accurate GUI, it provides visualization of aggregated throughput and averaged delay. The animation illustrates the throughput/delay per station or per link. It also displays the ratio between offered throughput and action throughput (red and blue blocks).

![jemula](https://bitbucket.org/lfield/jemula802/raw/8bc1b01040a1fcd2c245e467bd56e4782cc393c4/resources/Jemula802-example04.png)

![jemula](https://bitbucket.org/lfield/jemula802/raw/8bc1b01040a1fcd2c245e467bd56e4782cc393c4/resources/Jemula802-example05.png)
