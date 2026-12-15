

def test_unknown_stored_category_reads_as_fyi():
    from inboxish.models import Category
    from inboxish.store import _category

    assert _category("needs_me") == Category.NEEDS_ME
    assert _category("from_a_newer_version") == Category.FYI
