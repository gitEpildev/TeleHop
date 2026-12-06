"""Disposable SQL servers for local and GitHub Actions verification."""
from contextlib import contextmanager
import subprocess
import time


@contextmanager
def database(flavour, env):
    image, client = ("mysql:8.4", "mysql") if flavour == "mysql" else ("mariadb:11.4", "mariadb")
    container = subprocess.check_output(["docker", "run", "--rm", "--detach", "-p", "127.0.0.1::3306",
        "-e", "MYSQL_DATABASE=telehop_ci", "-e", "MYSQL_USER=telehop", "-e", "MYSQL_PASSWORD=ci-password",
        "-e", "MYSQL_RANDOM_ROOT_PASSWORD=yes", image], text=True).strip()
    try:
        port = subprocess.check_output(["docker", "port", container, "3306/tcp"], text=True).strip().split(":")[-1]
        env.update(MYSQL_PORT=port, MYSQL_PWD="ci-password", TELEHOP_TEST_DB_CONTAINER=container, TELEHOP_TEST_DB_CLIENT=client)
        for _ in range(90):
            check = subprocess.run(["docker", "exec", "-e", "MYSQL_PWD", container, client, "-u", "telehop",
                                    "--protocol=tcp", "telehop_ci", "-e", "SELECT 1"], env=env, capture_output=True)
            if check.returncode == 0:
                break
            time.sleep(1)
        else:
            raise RuntimeError(f"{image} did not accept test connections")
        yield
    finally:
        subprocess.run(["docker", "stop", container], check=True, stdout=subprocess.DEVNULL)
