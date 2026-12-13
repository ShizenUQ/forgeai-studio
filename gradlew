#!/bin/sh
# Gradle wrapper bootstrapper — GitHub Actions also stages Gradle 8.9 via gradle/actions/setup-gradle@v4.
exec gradle "$@"
