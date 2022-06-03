# CarImportsDemo

Android Studio broke IDE resolution of android "Car" library between Bumblebee and Chipmunk.

Note that apps will build and run OK, but development is a lot more painful for automotive with the
IDE showing red instead of supporting autocomplete etc.

## Demonstrating correct IDE behavior
 - Open this project in Android Studio "Artic Fox" patch 4 or "Bumblebee" patch 3
 - Open file `app/src/main/java/com/example/carimportsdemo/automotive/CarHelper.kt`
 - Should observe that code appears correctly as per screenshot attached below

## Demonstrating incorrect IDE behavior
- Open this project in "Chipmunk" or "Chipmunk" patch 1
- Open file `app/src/main/java/com/example/carimportsdemo/automotive/CarHelper.kt`
- Should observe that class shows red in IDE instead of resolving properly

## Screenshots
Bumblebee Patch 3 (correct "Car" library resolution):
![alt text](docs/screenshots/bumblebee_patch_3.png "Car library resolves OK in Bumblebee Patch 3")

Chipmunk ("Car" library fails to resolve, red in IDE):
![alt text](docs/screenshots/chipmunk_patch_1.png "Car library resolve fail in Chipmunk")

## Building the project
Regardless of whether IDE shows red or not, project will build and run OK; message will be different
depending on whether running on automotive device or non-automotive phone/emulator.