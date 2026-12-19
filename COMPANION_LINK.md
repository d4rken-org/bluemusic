---
layout: plain
permalink: /companion-link
title: "Linking devices as companion devices"
---

# Linking devices as companion devices

From Android 13, BlueMusic can link each of your Bluetooth devices as a *companion device*. Android then treats
BlueMusic as the app that belongs to that device and gives it a few extra rights while the device is around.

## What it does

| Android version | Linking                                                                                                  |
|-----------------|----------------------------------------------------------------------------------------------------------|
| 8 to 12         | Not available.                                                                                           |
| 13 to 16        | Optional. BlueMusic can start in the background more reliably. On some phones (seen from Android 15), Android can restart it if it gets closed while the device is connected. |
| 17 and newer    | Needed. Android 17 blocks volume changes from apps running in the background. Without the link, BlueMusic can't set the device's volumes. |

## How to link a device

Tap *Link as companion device* on the device's card on the dashboard, or in the device's settings. Android shows a
dialog asking whether BlueMusic may access the device. Choose *Allow*.

On Android 13 to 16 you can dismiss the prompt on the dashboard. The device's settings keep offering the link, and
show *Linked as companion device* once it's done.

## Battery optimization

While a linked device is around, Android exempts BlueMusic from battery optimization by itself. The details depend
on the Android version:

- On Android 13, the exemption stays once a device is linked.
- On Android 16, it ends when the linked device goes away. Some phones also turn off an exemption you granted
  yourself at that moment.
- On Android 17, it ends when the linked device goes away. An exemption you granted yourself stayed in our tests.

Features that run without a Bluetooth device, like those for the phone speaker, still need you to turn off battery
optimization for BlueMusic on Android 17. BlueMusic shows a card on the dashboard when that's the case.

## Removing a link

Tap *Unlink* in the device's settings and confirm to remove the link. Removing the device from BlueMusic also
removes it.
