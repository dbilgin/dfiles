"""Run against a disposable emulator with both debug APKs installed, never a personal device."""
import asyncio
from pathlib import Path
import subprocess
import sys
import tempfile

import asyncssh


class Fixture(asyncssh.SSHServer):
    def connection_made(self, conn):
        self.username = None
        self.first_factor = False
        # The fixture needs SSH partial success after AsyncSSH verifies the key
        # signature. Its server API doesn't otherwise expose multi-step sign-in.
        complete = conn.send_userauth_success

        async def finish_factor():
            if self.username == "key-otp" and not self.first_factor:
                self.first_factor = True
                conn.send_userauth_failure(True)
            else:
                await complete()

        conn.send_userauth_success = finish_factor

    def begin_auth(self, username):
        self.username = username
        return True

    def password_auth_supported(self):
        return self.username in ("tester", "password-otp")

    def public_key_auth_supported(self):
        return self.username in ("tester", "key-otp") and not self.first_factor

    def kbdint_auth_supported(self):
        return self.username == "password-otp" or (self.username == "key-otp" and self.first_factor)

    def get_kbdint_challenge(self, username, lang, submethods):
        prompt = "Authentication code: " if self.first_factor else "Password: "
        return "", "", "en-US", [(prompt, False)]

    def validate_kbdint_response(self, username, responses):
        if self.first_factor:
            return list(responses) == ["012345"]
        if username == "password-otp" and list(responses) == ["fixture"]:
            self.first_factor = True
            return self.get_kbdint_challenge(username, "", "")
        return False

    def validate_password(self, username, password):
        # Offer plain password as well, so an incorrect code must not fall back.
        return username in ("tester", "password-otp") and password == "fixture"

    def validate_public_key(self, username, key):
        return username in ("tester", "key-otp") and key == identity.convert_to_public()


def adb(*args, **kwargs):
    return subprocess.run(["adb", "-s", sys.argv[1], *args], check=True, **kwargs)


async def main():
    if len(sys.argv) != 2 or not sys.argv[1].startswith("emulator-"):
        sys.exit("Specify a disposable Android emulator serial")
    host = asyncssh.generate_private_key("ssh-ed25519")
    with tempfile.TemporaryDirectory() as root:
        docs = Path(root) / "docs"
        docs.mkdir()
        (docs / "hello.txt").write_text("Generic SFTP test")
        async with asyncssh.listen("127.0.0.1", 19222, server_factory=Fixture, server_host_keys=[host],
                                   sftp_factory=lambda chan: asyncssh.SFTPServer(chan, chroot=root)):
            port = "tcp:19222"
            run_as = "run-as com.dbilgin.dfiles "
            adb("reverse", "--no-rebind", port, port)
            try:
                adb("shell", run_as + "sh -c 'mkdir -p cache && cat > cache/fixture-key'",
                    input=identity.export_private_key(passphrase="fixture"))
                result = await asyncio.to_thread(
                    adb, "shell", "am", "instrument", "-w", "-e", "sftpFixture", "true",
                    "-e", "fingerprint", host.get_fingerprint(),
                    "-e", "class", "com.dbilgin.dfiles.SftpTest",
                    "com.dbilgin.dfiles.test/androidx.test.runner.AndroidJUnitRunner",
                    stdout=subprocess.PIPE, text=True)
                print(result.stdout)
                if "OK (6 tests)" not in result.stdout:
                    sys.exit("SFTP fixture failed")
            finally:
                adb("reverse", "--remove", port)
                adb("shell", run_as + "rm -f cache/fixture-key")


if __name__ == "__main__":
    identity = asyncssh.generate_private_key("ssh-ed25519")
    asyncio.run(main())
