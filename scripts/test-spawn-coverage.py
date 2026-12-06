"""Add the spawn directory's real SQL regressions to a clean Maven coverage report."""
import os
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

from docker_database import database


ROOT = Path(__file__).resolve().parents[1]
TARGET = ROOT / "common/target"
PROBE = ROOT / ".github/tests/network/SpawnDirectoryCheck.java"


def main():
    execution_data = TARGET / "jacoco.exec"
    if not execution_data.is_file() or not execution_data.stat().st_size:
        raise SystemExit("Run mvn clean verify before collecting database coverage.")

    with TemporaryDirectory() as temp:
        agent = Path(temp) / "agent"
        dependencies = Path(temp) / "classpath"
        # Maven supplies the same agent and unshaded classes used by the unit tests.
        subprocess.run([
            "mvn", "-q", "-ntp", "-pl", "common", "jacoco:prepare-agent",
            "org.apache.maven.plugins:maven-dependency-plugin:3.7.0:build-classpath",
            "-DincludeScope=runtime", f"-Dmdep.outputFile={dependencies}",
            "org.apache.maven.plugins:maven-help-plugin:3.6.0:evaluate",
            "-Dexpression=argLine", f"-Doutput={agent}",
        ], cwd=ROOT, check=True)
        java_agent = agent.read_text().strip().strip('"')
        classpath = os.pathsep.join([str(TARGET / "classes"), dependencies.read_text().strip()])
        for engine in ("mysql", "mariadb"):
            env = os.environ.copy()
            before = execution_data.stat().st_size
            with database(engine, env):
                subprocess.run(["java", java_agent, "-cp", classpath, PROBE], env=env, cwd=ROOT, check=True)
            if execution_data.stat().st_size <= before:
                raise RuntimeError(f"{engine} did not append coverage to {execution_data}")
            print(f"Recorded {engine} spawn directory regression", flush=True)

    subprocess.run(["mvn", "-B", "-ntp", "-pl", "common", "jacoco:report"], cwd=ROOT, check=True)


if __name__ == "__main__":
    main()
