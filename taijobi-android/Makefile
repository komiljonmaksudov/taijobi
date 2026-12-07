# taijobi Android. JDK from Android Studio, like Eigenheim.
JAVA_HOME ?= /Applications/Android Studio.app/Contents/jbr/Contents/Home
ADB ?= $(HOME)/Library/Android/sdk/platform-tools/adb
export JAVA_HOME
export PATH := $(JAVA_HOME)/bin:$(PATH)

.PHONY: native build test install

native:
	../scripts/build-android.sh

build: native
	./gradlew assembleFullDebug

test:
	./gradlew :app:testFullDebugUnitTest

# Asks no questions: run it only on the emulator, or after the user said yes.
install: build
	$(ADB) install -r app/build/outputs/apk/full/debug/app-full-debug.apk
