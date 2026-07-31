import subprocess
import os
import sys

JDK_URL = "https://download.oracle.com/java/25/latest/jdk-25_linux-x64_bin.deb"
JDK_FILE = "jdk-25_linux-x64_bin.deb"
USER_ID = "{USER_ID}"

def run_command(command, check=False):
    result = subprocess.run(command, capture_output=True, text=True)
    print("\n>>> Running:", " ".join(command))
    print(result.stdout)
    print(result.stderr)

    if check and result.returncode != 0:
        print("Command failed. Stopping script.")
        sys.exit(1)

    return result


def java_25_installed():
    try:
        result = subprocess.run(["java", "-version"], capture_output=True, text=True)
        return "25" in result.stderr
    except FileNotFoundError:
        return False


def install_java_25():
    if java_25_installed():
        print("Java 25 already installed.")
        return

    print("Downloading Java 25...")
    run_command(["wget", JDK_URL, "-O", JDK_FILE], check=True)

    print("Installing Java 25...")
    run_command(["sudo", "dpkg", "-i", JDK_FILE], check=True)

    print("Fixing dependencies if needed...")
    run_command(["sudo", "apt", "-f", "install", "-y"])

    print("Verifying installation...")
    run_command(["java", "-version"], check=True)
    run_command(["javac", "-version"], check=True)


def schedulingUsingJavaCSP():
    """
    Wrapper to call the Java CSP solver via command line.
    """

    install_java_25()

    print("Compiling Java project...")
    run_command([
        "javac",
        "-cp",
        f"/home/{USER_ID}/javaCSP/Flowtime_2/lib/*",
        "-d",
        f"/home/{USER_ID}/javaCSP/Flowtime_2/bin",
        f"/home/{USER_ID}/javaCSP/Flowtime_2/src/Main.java"
    ], check=True)

    print("Running Java program...")
    run_command([
        "java",
        "-cp",
        f"/home/{USER_ID}/javaCSP/Flowtime_2/bin:/home/{USER_ID}/javaCSP/Flowtime_2/lib/*",
        "main.Main"
    ], check=True)

    transfers = {}
    works = {}

    return transfers, works


if __name__ == "__main__":
    model_output_path = f"/home/{USER_ID}/javaCSP/Flowtime_2/outputs"
    schedulingUsingJavaCSP()