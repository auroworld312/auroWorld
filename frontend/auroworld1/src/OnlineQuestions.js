import { useId, useState } from 'react';
import { uploadToB2, safeSegment } from './b2Storage';
import { supabase } from './utils/supabaseClient.js';

const getToken = async () => (await supabase.auth.getSession()).data.session?.access_token;
const MAX_AUDIO_BYTES = 20 * 1024 * 1024;
const AUDIO_EXTENSION = /\.(mp3|m4a|wav|ogg|aac|webm)$/i;

export const emptyQuestion = () => ({ prompt: '', options: ['', '', '', ''], answer: null, explanation: '', audioKey: null });

// Required for every question: the prompt, at least two filled options, and a correct answer that points to a filled option.
// The explanation and audio clip are optional.
export function validateQuestions(questions) {
  if (!questions.length || questions.length > 100) throw new Error('Add at least 1 question.');
  questions.forEach((q, i) => {
    const label = `Question ${i + 1}: `;
    if (!q.prompt.trim()) throw new Error(label + 'Enter the question.');
    const filled = q.options.filter(option => option.trim());
    if (filled.length < 2) throw new Error(label + 'Fill in at least two options.');
    if (!Number.isInteger(q.answer) || q.answer < 0 || q.answer >= q.options.length) throw new Error(label + 'Choose the correct answer.');
    if (!q.options[q.answer]?.trim()) throw new Error(label + 'The correct answer must be one of the filled options.');
  });
}

export default function OnlineQuestions({ questions, onChange, locked = false, courseId }) {
  const prefix = useId();
  const [uploadingIndex, setUploadingIndex] = useState(null);

  function change(index, patch) { onChange(questions.map((q, i) => i === index ? { ...q, ...patch } : q)); }

  async function chooseAudio(index, file) {
    if (!file) return;
    if (!courseId) { alert('The course could not be identified. Reload the page and try again.'); return; }
    if (!file.type.startsWith('audio/') && !AUDIO_EXTENSION.test(file.name)) { alert('Choose an audio file (MP3, M4A, WAV, OGG, AAC or WebM).'); return; }
    if (file.size > MAX_AUDIO_BYTES) { alert('Audio clips must be 20 MB or smaller.'); return; }
    setUploadingIndex(index);
    try {
      const key = `course/${courseId}/quiz/${Date.now()}_${safeSegment(file.name)}`;
      await uploadToB2(file, key, getToken);
      change(index, { audioKey: key });
    } catch (e) {
      alert('Audio upload failed: ' + e.message);
    } finally {
      setUploadingIndex(null);
    }
  }

  return <section className="online-builder">
    <div className="quiz-row quiz-between"><h3>Online Questions</h3><span className="quiz-tag">{questions.length} questions · Single choice</span></div>
    <p className="quiz-muted">Enter each question separately. All questions have equal weight. Students see answers and explanations only after submitting.</p>
    {locked && <p className="quiz-muted">Questions are locked because a student has submitted. Create a new quiz to use different questions.</p>}
    <fieldset disabled={locked}>
      {questions.map((q, index) => <section className="quiz-card" key={index}>
        <div className="quiz-row quiz-between"><h4>Question {index + 1}</h4><button type="button" onClick={() => onChange(questions.filter((_, i) => i !== index))}>Remove Question {index + 1}</button></div>
        <label htmlFor={`${prefix}-${index}-prompt`}>Question {index + 1} text</label>
        <textarea id={`${prefix}-${index}-prompt`} maxLength={10000} value={q.prompt} onChange={e => change(index, { prompt: e.target.value })} />

        <div className="quiz-audio-editor">
          <label htmlFor={`${prefix}-${index}-audio`}>Audio clip (optional)</label>
          <input id={`${prefix}-${index}-audio`} type="file" accept="audio/*,.mp3,.m4a,.wav,.ogg,.aac,.webm"
            disabled={uploadingIndex !== null}
            onChange={e => { const file = e.target.files?.[0]; e.target.value = ''; chooseAudio(index, file); }} />
          {uploadingIndex === index && <span role="status" className="quiz-muted">Uploading audio…</span>}
          {q.audioKey && uploadingIndex !== index && <div className="quiz-row">
            <span className="quiz-muted">Audio clip attached. Students will see a play button next to this question.</span>
            <button type="button" onClick={() => change(index, { audioKey: null })}>Remove audio</button>
          </div>}
        </div>

        {q.options.map((option, optionIndex) => <div className="online-builder-option" key={optionIndex}>
          <div><label htmlFor={`${prefix}-${index}-${optionIndex}`}>Option {String.fromCharCode(65 + optionIndex)}</label>
            <input id={`${prefix}-${index}-${optionIndex}`} maxLength={2000} value={option} onChange={e => change(index, { options: q.options.map((v, i) => i === optionIndex ? e.target.value : v) })} /></div>
          <button type="button" disabled={q.options.length <= 2} aria-label={`Remove option ${String.fromCharCode(65 + optionIndex)} from question ${index + 1}`} onClick={() => change(index, { options: q.options.filter((_, i) => i !== optionIndex), answer: q.answer === optionIndex ? null : q.answer > optionIndex ? q.answer - 1 : q.answer })}>Remove</button>
        </div>)}
        <button type="button" disabled={q.options.length >= 8} onClick={() => change(index, { options: [...q.options, ''] })}>Add Option</button>
        <label htmlFor={`${prefix}-${index}-answer`}>Correct answer for question {index + 1}</label>
        <select id={`${prefix}-${index}-answer`} value={q.answer ?? ''} onChange={e => change(index, { answer: e.target.value === '' ? null : Number(e.target.value) })}>
          <option value="">Select correct answer</option>
          {q.options.map((_, i) => <option key={i} value={i}>Option {String.fromCharCode(65 + i)}</option>)}
        </select>
        <label htmlFor={`${prefix}-${index}-explanation`}>Explanation for question {index + 1} (optional)</label>
        <textarea id={`${prefix}-${index}-explanation`} maxLength={10000} value={q.explanation} onChange={e => change(index, { explanation: e.target.value })} />
      </section>)}
      <button type="button" disabled={questions.length >= 100} onClick={() => onChange([...questions, emptyQuestion()])}>Add Question</button>
    </fieldset>
  </section>;
}