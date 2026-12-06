"""Exercise upgrades from published split and profiled configurations on running servers."""
import argparse
import hashlib
import os
from pathlib import Path
import shutil
import subprocess

import yaml

from runtime_download import download, prepare_server
from server_smoke import SERVERS, boot, check_migration, configure, mysql, seed_legacy_homes, verify_install, filename


PREVIOUS = "3.0.1"
PUBLISHED = {"paper": "bc263be3f232ff08c23590422ae711e98bd44040934ac9748d7d1eb76285439c",
             "velocity": "e6b8efc9d889422d9713aa6eb92b56556310d8f913045b094fb90f191307b2c8"}


def config(path):
    return yaml.safe_load(path.read_text())


def previous_builds(directory, bundle):
    directory.mkdir()
    for platform, checksum in PUBLISHED.items():
        name = filename(platform, PREVIOUS)
        url = f"https://github.com/gitEpildev/TeleHop/releases/download/v{PREVIOUS}/{name}"
        download(directory / name, url, checksum)
    shutil.copyfile(bundle / "command-probe.jar", directory / "command-probe.jar")


def check_backups(data, saved):
    backups = data / "migrations/backups"
    assert backups.is_dir() and (data / "migrations/state.yml").is_file()
    assert (data / "migrations/history.log").is_file()
    entry = backups / config(data / "migrations/state.yml")["migration"]
    manifest = dict(line.split("  ", 1)[::-1] for line in (entry / "SHA256SUMS").read_text().splitlines())
    for relative, expected in saved.items():
        archived = entry / "original" / relative
        assert archived.read_bytes() == expected, relative
        assert hashlib.sha256(expected).hexdigest() == manifest[relative], relative


def check_existing_multi_profile(root, bundle, version):
    released = root / "released-profile"
    released.mkdir()
    old_version = "4.1.2"
    old_name = filename("paper", old_version)
    download(released / old_name, f"https://github.com/gitEpildev/TeleHop/releases/download/v{old_version}/{old_name}",
             "19639f5fcf9e82ed17af90b384e8535901a2e4d17c14fbef0bd30d9d5ff06604")
    shutil.copyfile(bundle / "command-probe.jar", released / "command-probe.jar")
    work = root / "existing-multi"
    work.mkdir()
    prepare_server(work, "paper", *SERVERS["paper-1.21.11"])
    configure(work, "paper", released, old_version)
    data = work / "plugins/TeleHop"
    (data / "config.yml").write_text("config-version: 1\nmode: MULTI\n")
    boot(work, "paper", False)
    profile = data / "config/multi"
    routes = profile / "regions.yml"
    routes.write_text("regions: {coast: {hub: hub, servers: [hub]}, mines: {hub: hub, servers: [hub]}}\n")
    rtp = profile / "rtp.yml"
    previous = config(rtp)["rtp"]
    assert previous["regions"] == {} and "use-network-locations" not in previous["gui"]["region-menu"]
    previous["dimensions"] = {"quarry": "world"}
    previous["gui"]["dimension-items"] = {"quarry": {"material": "MOSS_BLOCK", "name": "Our Quarry"}}
    rtp.write_text(yaml.safe_dump({"rtp": previous}, sort_keys=False))
    saved_inactive = (data / "config/custom/rtp.yml").read_bytes()
    saved_routes = routes.read_bytes()
    (work / "plugins" / old_name).rename(root / old_name)
    shutil.copyfile(bundle / filename("paper", version), work / "plugins" / filename("paper", version))
    boot(work, "paper", False, game="1.21.11")
    upgraded = config(rtp)["rtp"]
    assert upgraded["gui"]["region-menu"]["use-network-locations"] is False
    assert upgraded["dimensions"] == previous["dimensions"]
    assert upgraded["gui"]["dimension-items"] == previous["gui"]["dimension-items"]
    assert upgraded["gui"]["select-dimension-without-region"] == previous["gui"]["select-dimension-without-region"]
    assert routes.read_bytes() == saved_routes and (data / "config/custom/rtp.yml").read_bytes() == saved_inactive
    upgraded["gui"]["region-menu"]["use-network-locations"] = True
    rtp.write_text(yaml.safe_dump({"rtp": upgraded}, sort_keys=False))
    opted_in = rtp.read_bytes()
    boot(work, "paper", False, game="1.21.11")
    assert rtp.read_bytes() == opted_in
    print(f"Verified {old_version} MULTI upgrade, owner opt-in on restart, custom dimensions and inactive profile.", flush=True)


def upgrade(root, bundle, version):
    previous = root / "released"
    previous_builds(previous, bundle)
    seed_legacy_homes()
    for build in ("paper-1.21.11", "velocity-3.5"):
        platform, runtime_version = build.split("-", 1)
        work = root / platform
        work.mkdir()
        prepare_server(work, platform, *SERVERS[build])
        configure(work, platform, previous, PREVIOUS)
        boot(work, platform, False)
        data = work / "plugins" / ("TeleHop" if platform == "paper" else "telehop-velocity")
        if platform == "paper":
            # These files belong to the running published 3.0.1 JAR. V4 must import them.
            (data / "config/commands.yml").write_text("tp: [networktp, ntp]\nhub: [lobby, hub]\n")
            (data / "config/features.yml").write_text("features: {hub: true, rtp: false}\n")
            (data / "config/general.yml").write_text("server-name: preservation\nhub-server: preservation\n")
            with (data / "languages/en.yml").open("a") as language:
                language.write("\nowner-welcome: Welcome aboard!\n")
            files = ["config/WIKI.md", "config/commands.yml", "config/features.yml", "config/database.yml", "languages/en.yml"]
        else:
            with (data / "config.properties").open("a") as properties:
                properties.write("\nredis.ssl=true\nredis.ssl-verify=false\nredis.ssl-ca-cert=pki/custom-chain.pem\nproxy.id=existing-proxy\n")
            files = ["config.properties"]
        boot(work, platform, platform == "paper")
        # The released plugin backfills absent feature keys and command labels on startup.
        # These are the actual input bytes V4 must archive.
        saved = {name: (data / name).read_bytes() for name in files}
        old = work / "plugins" / filename(platform, PREVIOUS)
        old.rename(root / old.name)
        shutil.copyfile(bundle / filename(platform, version), work / "plugins" / filename(platform, version))
        boot(work, platform, platform == "paper", game=runtime_version)
        assert config(data / "config.yml")["mode"] == "SINGLE"
        check_backups(data, saved)
        check_migration()
        if platform == "paper":
            verify_install(data, bundle / filename("paper", version))
            assert config(data / "config/single/general.yml")["messaging"]["network-enabled"]
            settings = config(data / "config/single/features.yml")["features"]
            assert settings["hub"] and not settings["rtp"]
            assert config(data / "languages/en.yml")["owner-welcome"] == "Welcome aboard!"
            assert config(data / "config/database.yml")["mysql"]["port"] == int(os.environ["MYSQL_PORT"])
            assert mysql("SELECT hub_command FROM spawn_backends WHERE server='preservation'") == ["1"]
        else:
            redis = config(data / "config/redis.yml")["redis"]
            assert redis["ssl"] and not redis["ssl-verify"] and redis["ssl-ca-cert"] == "pki/custom-chain.pem"
            assert config(data / "config/single/servers.yml")["proxy"]["id"] == "existing-proxy"
            assert {f.name for f in (data / "config/single").iterdir()} == {"servers.yml", "messaging.yml"}
        state = (data / "migrations/state.yml").read_bytes()
        history = (data / "migrations/history.log").read_bytes()
        if platform == "paper":
            guide = data / "config/WIKI.md"
            stock = guide.read_bytes()
            custom = stock + b"\nLocal setup notes from the server owner.\n"
            guide.write_bytes(custom)
        boot(work, platform, platform == "paper", game=runtime_version)
        assert state == (data / "migrations/state.yml").read_bytes()
        assert history == (data / "migrations/history.log").read_bytes()
        if platform == "paper":
            assert guide.read_bytes() == custom
            # A tracked V4 directory can still contain an earlier distributed copy of the guide.
            previous_guide = saved["config/WIKI.md"]
            assert previous_guide != stock
            guide.write_bytes(previous_guide)
            boot(work, platform, True, game=runtime_version)
            assert guide.read_bytes() == stock
            print("Verified stock guide refresh and administrator notes on an existing V4 installation.", flush=True)
        print(f"Verified {platform} {PREVIOUS} to {version}, backup integrity, preserved data and repeat startup.", flush=True)

    check_existing_multi_profile(root, bundle, version)

    # The upgrade matrix exercises both database engines against the distribution's JDBC driver.
    subprocess.run(["java", "-cp", bundle / filename("velocity", version),
                    Path(__file__).with_name("network") / "SpawnDirectoryCheck.java"], check=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("bundle", type=Path)
    parser.add_argument("version")
    parser.add_argument("directory", type=Path)
    args = parser.parse_args()
    args.directory.mkdir(parents=True, exist_ok=False)
    upgrade(args.directory, args.bundle.resolve(), args.version)
