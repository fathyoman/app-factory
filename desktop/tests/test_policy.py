"""تستات سياسة الموافقة (فتحي، ٢٣ ديسمبر): فلوس ترفض، عادي يعدي، برّه المشروع يسأل.

التشغيل: python3 -m unittest discover -s tests -v  (من جوه desktop/)
"""
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from nova import policy  # noqa: E402

ROOT = "/tmp/nova-project"


class MoneyIsForbidden(unittest.TestCase):
    def test_payment_tool_is_refused(self):
        for argv in (["stripe", "payments", "create"], ["paypal", "send"], ["binance", "trade"]):
            decision, reason = policy.decide("proc.run", {"argv": argv}, [ROOT])
            self.assertEqual(decision, policy.DENY, argv)
            self.assertIn("money", reason)

    def test_money_subcommand_is_refused(self):
        decision, reason = policy.decide("proc.run", {"argv": ["npm", "publish"]}, [ROOT])
        self.assertEqual(decision, policy.DENY)
        decision, _ = policy.decide("proc.run", {"argv": ["pip", "upload"]}, [ROOT])
        self.assertEqual(decision, policy.DENY)

    def test_money_word_as_target_is_refused(self):
        decision, _ = policy.decide("proc.run", {"argv": ["open", "checkout"]}, [ROOT])
        self.assertEqual(decision, policy.DENY)

    def test_wallet_folder_is_refused(self):
        for argv in (["cat", "~/.ssh/id_rsa"], ["cp", "seed.txt", "x"], ["ls", "wallet/"]):
            decision, reason = policy.decide("proc.run", {"argv": argv}, [ROOT])
            self.assertEqual(decision, policy.DENY, argv)
            self.assertIn("wallet", reason)
        decision, _ = policy.decide("fs.write", {"path": "/tmp/nova-project/.env"}, [ROOT])
        self.assertEqual(decision, policy.DENY)

    def test_a_commit_that_mentions_payment_is_not_a_payment(self):
        # الكلمة في نص رسالة مش أمر دفع. لو التست ده وقع، الحارس هيقفل الشغل العادي.
        decision, reason = policy.decide(
            "proc.run", {"argv": ["git", "commit", "-m", "fix the payment bug"]}, [ROOT])
        self.assertEqual(decision, policy.AUTO, reason)


class OrdinaryWorkRunsWithoutAsking(unittest.TestCase):
    def test_builds_tests_and_local_git(self):
        for argv in (["ls", "-la"], ["git", "status"], ["git", "commit", "-m", "x"],
                     ["npm", "test"], ["gradle", "assembleDebug"], ["python3", "-m", "unittest"],
                     ["grep", "-r", "nova", "."], ["cat", "README.md"]):
            decision, reason = policy.decide("proc.run", {"argv": argv}, [ROOT])
            self.assertEqual(decision, policy.AUTO, argv + [reason])

    def test_writing_inside_the_project(self):
        decision, _ = policy.decide("fs.write", {"path": "/tmp/nova-project/a.txt"}, [ROOT])
        self.assertEqual(decision, policy.AUTO)
        decision, _ = policy.decide("fs.mkdir", {"path": "/tmp/nova-project/build"}, [ROOT])
        self.assertEqual(decision, policy.AUTO)


class LeavingTheProjectAsks(unittest.TestCase):
    def test_delete_outside_the_project_asks(self):
        decision, reason = policy.decide("fs.delete", {"path": "/tmp/other/a.txt"}, [ROOT])
        self.assertEqual(decision, policy.ASK)
        self.assertIn("outside", reason)

    def test_write_outside_the_project_asks(self):
        decision, _ = policy.decide("fs.write", {"path": "/tmp/other/a.txt"}, [ROOT])
        self.assertEqual(decision, policy.ASK)

    def test_uploading_asks(self):
        for argv in (["git", "push"], ["curl", "https://example.com"], ["scp", "a", "host:/b"],
                     ["gh", "release", "create"]):
            decision, _ = policy.decide("proc.run", {"argv": argv}, [ROOT])
            self.assertEqual(decision, policy.ASK, argv)

    def test_system_files_ask(self):
        for argv in (["sudo", "ls"], ["chmod", "777", "x"], ["rm", "-rf", "/etc/nova"]):
            decision, _ = policy.decide("proc.run", {"argv": argv}, [ROOT])
            self.assertEqual(decision, policy.ASK, argv)

    def test_absolute_path_outside_the_project_asks(self):
        decision, reason = policy.decide("proc.run", {"argv": ["cat", "/tmp/other/secret.txt"]}, [ROOT])
        self.assertEqual(decision, policy.ASK)
        self.assertIn("outside", reason)


class DenyBeatsAsk(unittest.TestCase):
    def test_money_wins_over_everything(self):
        decision, _ = policy.decide("proc.run", {"argv": ["sudo", "stripe", "payments"]}, [ROOT])
        self.assertEqual(decision, policy.DENY)


if __name__ == "__main__":
    unittest.main()
