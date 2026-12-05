package com.example.data.remote

object GitHubWorkflowTemplates {

    const val WORKFLOW_PATH = ".github/workflows/mohasin-cloud-build.yml"
    const val WORKFLOW_FILENAME = "mohasin-cloud-build.yml"

    fun generateAndroidBuildWorkflow(defaultJavaVersion: String = "17"): String = """
name: Mohasin APK Cloud Build

on:
  workflow_dispatch:
    inputs:
      build_type:
        description: 'Build target: debug_apk, release_apk, or release_aab'
        required: true
        default: 'debug_apk'
        type: choice
        options:
          - debug_apk
          - release_apk
          - release_aab
      java_version:
        description: 'JDK version (11, 17, or 21)'
        required: false
        default: '$defaultJavaVersion'
        type: choice
        options:
          - '11'
          - '17'
          - '21'

jobs:
  build:
    name: Compile Android Artifact
    runs-on: ubuntu-latest
    timeout-minutes: 25

    steps:
      - name: Checkout repository
        uses: actions/checkout@v4

      - name: Remove non-portable local.properties
        run: rm -f local.properties

      - name: Set up JDK ${'$'}{{ inputs.java_version || '$defaultJavaVersion' }}
        uses: actions/setup-java@v4
        with:
          distribution: 'temurin'
          java-version: ${'$'}{{ inputs.java_version || '$defaultJavaVersion' }}

      - name: Setup Android SDK
        uses: android-actions/setup-android@v3

      - name: Setup Gradle
        uses: gradle/actions/setup-gradle@v4

      - name: Ensure valid Gradle Wrapper
        run: |
          if [ -f "./gradlew" ] && [ -f "./gradle/wrapper/gradle-wrapper.jar" ]; then
            chmod +x ./gradlew
          else
            gradle wrapper --gradle-version 8.11.1
            chmod +x ./gradlew
          fi

      - name: Decode signing keystore (Release builds only)
        if: ${'$'}{{ inputs.build_type == 'release_apk' || inputs.build_type == 'release_aab' }}
        env:
          KEYSTORE_B64: ${'$'}{{ secrets.SIGNING_KEYSTORE_BASE64 }}
        run: |
          if [ -z "${'$'}KEYSTORE_B64" ]; then
            echo "ERROR: SIGNING_KEYSTORE_BASE64 secret is missing in GitHub repository secrets."
            exit 1
          fi
          echo "${'$'}KEYSTORE_B64" | base64 --decode > "${'$'}{{ runner.temp }}/release.keystore"

      - name: Build Debug APK
        if: ${'$'}{{ inputs.build_type == 'debug_apk' }}
        run: ./gradlew assembleDebug --stacktrace --no-daemon

      - name: Build Signed Release APK
        if: ${'$'}{{ inputs.build_type == 'release_apk' }}
        env:
          STORE_PASS: ${'$'}{{ secrets.SIGNING_STORE_PASSWORD }}
          KEY_ALIAS: ${'$'}{{ secrets.SIGNING_KEY_ALIAS }}
          KEY_PASS: ${'$'}{{ secrets.SIGNING_KEY_PASSWORD }}
        run: |
          ./gradlew assembleRelease \
            -Pandroid.injected.signing.store.file="${'$'}{{ runner.temp }}/release.keystore" \
            -Pandroid.injected.signing.store.password="${'$'}STORE_PASS" \
            -Pandroid.injected.signing.key.alias="${'$'}KEY_ALIAS" \
            -Pandroid.injected.signing.key.password="${'$'}KEY_PASS" \
            --stacktrace --no-daemon

      - name: Build Signed Release AAB
        if: ${'$'}{{ inputs.build_type == 'release_aab' }}
        env:
          STORE_PASS: ${'$'}{{ secrets.SIGNING_STORE_PASSWORD }}
          KEY_ALIAS: ${'$'}{{ secrets.SIGNING_KEY_ALIAS }}
          KEY_PASS: ${'$'}{{ secrets.SIGNING_KEY_PASSWORD }}
        run: |
          ./gradlew bundleRelease \
            -Pandroid.injected.signing.store.file="${'$'}{{ runner.temp }}/release.keystore" \
            -Pandroid.injected.signing.store.password="${'$'}STORE_PASS" \
            -Pandroid.injected.signing.key.alias="${'$'}KEY_ALIAS" \
            -Pandroid.injected.signing.key.password="${'$'}KEY_PASS" \
            --stacktrace --no-daemon

      - name: Clean temporary keystore
        if: always()
        run: rm -f "${'$'}{{ runner.temp }}/release.keystore"

      - name: Locate build outputs
        id: outputs
        run: |
          mkdir -p build_artifacts
          if [ "${'$'}{{ inputs.build_type }}" = "release_aab" ]; then
            find . -path "*/build/outputs/bundle/release/*.aab" -exec cp {} build_artifacts/ \;
          elif [ "${'$'}{{ inputs.build_type }}" = "release_apk" ]; then
            find . -path "*/build/outputs/apk/release/*.apk" -exec cp {} build_artifacts/ \;
          else
            find . -path "*/build/outputs/apk/debug/*.apk" -exec cp {} build_artifacts/ \;
          fi
          ls -la build_artifacts

      - name: Upload Build Artifact
        uses: actions/upload-artifact@v4
        with:
          name: mohasin-${'$'}{{ inputs.build_type }}
          path: build_artifacts/*
          if-no-files-found: error
          retention-days: 14
    """.trimIndent()
}
