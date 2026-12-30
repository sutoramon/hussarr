const choices = document.querySelector('.choices');
const screenImage = document.querySelector('#screen');
const captions = document.querySelectorAll('#captions p');
const buttons = [...choices.querySelectorAll('button')];
const source = screenImage.src;

screenImage.addEventListener('error', () => {
  screenImage.alt = screenImage.dataset.error;
});

buttons.forEach((button, index) => {
  button.addEventListener('click', () => {
    buttons.forEach((item, i) => {
      item.setAttribute('aria-pressed', String(i === index));
      captions[i].hidden = i !== index;
    });
    screenImage.alt = button.textContent;
    screenImage.src = new URL(button.dataset.shot + '.png', source).href;
  });
});
choices.hidden = false;
