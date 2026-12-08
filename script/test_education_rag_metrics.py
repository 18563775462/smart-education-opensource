import unittest

from education_rag_quality_eval import document_metrics


class RagMetricsTest(unittest.TestCase):
    def test_duplicate_segments_do_not_count_as_multiple_relevant_documents(self):
        result = document_metrics([{"documentId": 1}, {"documentId": 1}, {"documentId": 2}], [1, 2])
        self.assertEqual(result["rankedDocumentIds"], [1, 2])
        self.assertEqual(result["recall"], 1)
        self.assertEqual(result["ndcg"], 1)

    def test_irrelevant_before_hit_lowers_rank_metrics(self):
        result = document_metrics([{"documentId": 9}, {"documentId": 1}], [1])
        self.assertEqual(result["reciprocalRank"], 0.5)
        self.assertAlmostEqual(result["ndcg"], 0.6309297536)

    def test_empty_and_missing_relevant_documents_count_as_misses(self):
        self.assertEqual(document_metrics([], [1])["ndcg"], 0)
        self.assertEqual(document_metrics([{"documentId": 1}], [1, 2])["recall"], 0.5)
        self.assertLess(document_metrics([{"documentId": 1}], [1, 2])["ndcg"], 1)

    def test_unlabelled_query_is_not_automatically_successful(self):
        with self.assertRaises(ValueError):
            document_metrics([], [])
