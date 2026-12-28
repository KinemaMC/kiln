Name:           kiln
Version:        %{?kiln_version}%{!?kiln_version:0.1.0}
Release:        1%{?dist}
Summary:        KinemaMC model unpacking, restoration & format converter
License:        MIT
URL:            https://github.com/KinemaMC/kiln
BuildArch:      noarch
Requires:       java-17-openjdk-headless >= 1:17
Recommends:     blender

%description
Kiln unpacks, restores, and converts YSM, MXC, Blockbench (.bbmodel),
CPM, Figura, and glTF/GLB models into unencrypted YSM packages,
Blockbench projects, Bedrock geometry, or Blender bundles.
Ships with a native CLI (agent-friendly --json) and an 8-language local WebUI.

%install
rm -rf %{buildroot}
install -Dm644 %{kiln_stage}/kiln-all.jar %{buildroot}/usr/share/java/kiln/kiln-all.jar
install -Dm644 %{kiln_stage}/kiln.desktop %{buildroot}/usr/share/applications/kiln.desktop
install -Dm644 %{kiln_stage}/LICENSE %{buildroot}/usr/share/licenses/%{name}/LICENSE
install -Dm644 %{kiln_stage}/PROVENANCE.md %{buildroot}/usr/share/doc/%{name}/PROVENANCE.md
install -Dm755 /dev/stdin %{buildroot}/usr/bin/kiln <<'EOF'
#!/usr/bin/env sh
exec java -Dfile.encoding=UTF-8 -jar /usr/share/java/kiln/kiln-all.jar "$@"
EOF

%files
%license /usr/share/licenses/%{name}/LICENSE
%doc /usr/share/doc/%{name}/PROVENANCE.md
/usr/share/java/kiln/kiln-all.jar
/usr/bin/kiln
/usr/share/applications/kiln.desktop

%changelog
* Mon Dec 28 2026 KinemaMC - 0.1.0-1
- Initial packaged release (no Snap).
