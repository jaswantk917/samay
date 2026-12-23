#!/usr/bin/env bash
set -euo pipefail

# Allow non-interactive shells sourcing ~/.bashrc to pick up exported env vars.
sed -i '/case \$- in/,/esac/d' ~/.bashrc 2>/dev/null || true

export ANDROID_HOME="${ANDROID_HOME:-/opt/android-sdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
if [ -d /usr/lib/jvm/java-21-openjdk-amd64 ]; then
  export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}"
fi
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$HOME/.local/bin:$PATH"

for line in \
  ${JAVA_HOME:+"export JAVA_HOME=$JAVA_HOME"} \
  "export ANDROID_HOME=$ANDROID_HOME" \
  "export ANDROID_SDK_ROOT=$ANDROID_SDK_ROOT" \
  'export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$HOME/.local/bin:$PATH"'; do
  grep -qxF "$line" ~/.bashrc || echo "$line" >> ~/.bashrc
done

# Redirect Maven Central to Google's official mirror to avoid HTTP 429 rate limits on shared cloud IPs.
mkdir -p ~/.gradle/init.d
cat > ~/.gradle/init.d/maven-central-mirror.gradle << 'EOF'
def mirrorUrl = "https://maven-central.storage-download.googleapis.com/maven2/"

def redirectMavenCentral = { ArtifactRepository repo ->
    if (repo instanceof MavenArtifactRepository && repo.url != null) {
        def urlStr = repo.url.toString()
        if (urlStr.startsWith("https://repo.maven.apache.org/maven2") ||
            urlStr.startsWith("http://repo.maven.apache.org/maven2") ||
            urlStr.startsWith("https://repo1.maven.org/maven2") ||
            urlStr.startsWith("http://repo1.maven.org/maven2")) {
            repo.setUrl(mirrorUrl)
        }
    }
}

gradle.beforeSettings { settings ->
    settings.pluginManagement.repositories.all(redirectMavenCentral)
    settings.dependencyResolutionManagement.repositories.all(redirectMavenCentral)
}

gradle.allprojects { proj ->
    proj.buildscript.repositories.all(redirectMavenCentral)
    proj.repositories.all(redirectMavenCentral)
}
EOF

if [ ! -f "$ANDROID_HOME/licenses/android-sdk-license" ]; then
  yes | sdkmanager --licenses >/dev/null 2>&1 || true
fi

SDK_PKGS=(
  "platforms;android-37.1"
  "build-tools;37.0.0"
)
MISSING_PKGS=()
for pkg in "${SDK_PKGS[@]}"; do
  [ -d "$ANDROID_HOME/${pkg//;//}" ] || MISSING_PKGS+=("$pkg")
done
if [ "${#MISSING_PKGS[@]}" -gt 0 ]; then
  yes | sdkmanager --licenses >/dev/null 2>&1 || true
  sdkmanager --install "${MISSING_PKGS[@]}"
fi

if ! command -v android >/dev/null 2>&1; then
  ARCH="$(uname -m)"
  if [ "$(uname -s)" = "Linux" ] && { [ "$ARCH" = "x86_64" ] || [ "$ARCH" = "aarch64" ]; }; then
    CLI_ARCH="$ARCH"
    [ "$CLI_ARCH" = "aarch64" ] && CLI_ARCH="arm64"
    curl -fsSL "https://dl.google.com/android/cli/latest/linux_${CLI_ARCH}/install.sh" | bash || true
  fi
fi
