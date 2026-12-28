#!/usr/bin/env sh
set -eu
VERSION="${1:?usage: build-deb.sh <version> <stage-dir> <out-deb>}"
STAGE="${2:?usage: build-deb.sh <version> <stage-dir> <out-deb>}"
OUT_DEB="${3:?usage: build-deb.sh <version> <stage-dir> <out-deb>}"

ROOT="$(mktemp -d)"
trap 'rm -rf "$ROOT"' EXIT

mkdir -p "$ROOT/DEBIAN" \
         "$ROOT/usr/share/java/kiln" \
         "$ROOT/usr/bin" \
         "$ROOT/usr/share/applications" \
         "$ROOT/usr/share/doc/kiln"

install -m644 "$STAGE/kiln-all.jar" "$ROOT/usr/share/java/kiln/kiln-all.jar"
install -m644 "$STAGE/kiln.desktop" "$ROOT/usr/share/applications/kiln.desktop"
install -m644 "$STAGE/LICENSE" "$ROOT/usr/share/doc/kiln/copyright"
install -m644 "$STAGE/PROVENANCE.md" "$ROOT/usr/share/doc/kiln/PROVENANCE.md"

cat > "$ROOT/usr/bin/kiln" <<'EOF'
#!/usr/bin/env sh
exec java -Dfile.encoding=UTF-8 -jar /usr/share/java/kiln/kiln-all.jar "$@"
EOF
chmod 755 "$ROOT/usr/bin/kiln"

cat > "$ROOT/DEBIAN/control" <<EOF
Package: kiln
Version: ${VERSION}
Section: graphics
Priority: optional
Architecture: all
Maintainer: KinemaMC <https://github.com/KinemaMC/kiln>
Depends: default-jre-headless (>= 2:1.17) | openjdk-17-jre-headless | temurin-17-jdk
Suggests: blender
Homepage: https://github.com/KinemaMC/kiln
Description: KinemaMC model unpacking, restoration & format converter
 Unpacks, restores, and converts YSM, MXC, Blockbench (.bbmodel),
 CPM, Figura, and glTF/GLB models into unencrypted YSM packages,
 Blockbench projects, Bedrock geometry, or Blender bundles.
 Includes both a scriptable CLI (--json) and an 8-language local WebUI.
EOF

dpkg-deb --build --root-owner-group "$ROOT" "$OUT_DEB"
